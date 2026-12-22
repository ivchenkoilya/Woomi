-- Agent secrets are generated only on the VPS. Store a SHA-256 fingerprint out of band.
create schema woomi_ops;
revoke all on schema woomi_ops from public,anon,authenticated;
grant usage on schema woomi_ops to anon,authenticated;
create table woomi_ops.nodes(
 server uuid primary key references alive.servers(id) on delete cascade,
 endpoint inet not null unique check(family(endpoint)=4 and masklen(endpoint)=32),
 fingerprint bytea not null unique check(octet_length(fingerprint)=32),
 server_key text, owner_key text, max_peers int not null default 32 check(max_peers between 1 and 252)
);
create table woomi_ops.peers(
 server uuid not null references woomi_ops.nodes on delete cascade,
 uid uuid not null, device uuid not null,
 sid uuid not null references alive.sessions(id) on delete cascade,
 slot int not null check(slot between 3 and 254),
 pub text not null, expires timestamptz not null, applied boolean not null default false,
 foreign key(uid,device) references alive.devices on delete cascade,
 primary key(server,uid,device),unique(server,slot),unique(server,pub)
);
create index by_session on woomi_ops.peers(sid);
create index by_device on woomi_ops.peers(uid,device);
alter table woomi_ops.nodes enable row level security;
alter table woomi_ops.peers enable row level security;
revoke all on all tables in schema woomi_ops from public,anon,authenticated;

create function woomi_ops.directory() returns jsonb language sql stable security definer set search_path='' as $$
 select jsonb_build_object('servers',coalesce(jsonb_agg(jsonb_build_object('id',s.id,'city',s.city,
 'country',s.country,'protocol',s.protocol,'plan',s.plan,'endpoint',host(n.endpoint),
 'available',coalesce(s.available and s.checked_at>now()-interval '45 seconds',false),
 'load',case when s.checked_at>now()-interval '45 seconds' then s.load end) order by s.city),'[]'::jsonb))
 from alive.servers s left join woomi_ops.nodes n on s.id=n.server where s.controlled
$$;

create function woomi_ops.claim(client_key text) returns jsonb language plpgsql security definer set search_path='' as $$
declare
 u uuid:=auth.uid(); sess uuid:=(auth.jwt()->>'session_id')::uuid; dev uuid;
 node woomi_ops.nodes; peer woomi_ops.peers; next_slot int; quota int;
begin
 select a.device into dev from alive.sessions a join alive.devices d on d.uid=a.uid and d.id=a.device
 where a.uid=u and a.id=sess and d.platform='Android' and alive.valid_session(u,sess);
 if dev is null then return '{"state":"session"}'; end if;
 if not alive.hit('free:'||u,interval '1 minute',36) then return '{"state":"limited"}'; end if;
 if client_key is null or client_key !~ '^[A-Za-z0-9+/]{43}=$'
    or encode(decode(client_key,'base64'),'base64')<>client_key or client_key=encode(decode(repeat('00',32),'hex'),'base64')
 then return '{"state":"invalid"}'; end if;
 select n.* into node from woomi_ops.nodes n join alive.servers s on s.id=n.server
 where n.endpoint='2.26.87.140'::inet and s.controlled and s.plan='FREE' and s.available
 and s.checked_at>now()-interval '45 seconds' and n.server_key is not null for update of n;
 if not found then return '{"state":"offline"}'; end if;
 if client_key in(node.server_key,node.owner_key) then return '{"state":"invalid"}'; end if;
 select devices into quota from alive.plans where code=coalesce(
  (select plan from alive.subscriptions where uid=u and not revoked and expires>now()),'FREE');
 delete from woomi_ops.peers where server=node.server and (expires<=now() or not alive.valid_session(uid,sid));
 select * into peer from woomi_ops.peers where server=node.server and uid=u and device=dev;
 if found then
   if peer.pub<>client_key then return '{"state":"limit"}'; end if;
   update woomi_ops.peers set sid=sess,expires=now()+interval '24 hours'
    where server=node.server and device=dev and uid=u returning * into peer;
 else
   if (select count(*) from woomi_ops.peers where uid=u and server=node.server)>=quota
      or exists(select 1 from woomi_ops.peers where server=node.server and pub=client_key)
   then return '{"state":"limit"}'; end if;
   select i into next_slot from generate_series(3,2+node.max_peers) i where not exists(
    select 1 from woomi_ops.peers where server=node.server and slot=i) order by i limit 1;
   if next_slot is null then return '{"state":"full"}'; end if;
   insert into woomi_ops.peers(server,uid,device,sid,slot,pub,expires)
    values(node.server,u,dev,sess,next_slot,client_key,now()+interval '24 hours') returning * into peer;
 end if;
 if not peer.applied then return '{"state":"pending"}'; end if;
 return jsonb_build_object('state','ready','server_key',node.server_key,'device',dev,'slot',peer.slot,'until',peer.expires);
end $$;

create function woomi_ops.sync(credential text,wg_key text,owner_pub text,installed jsonb) returns jsonb
language plpgsql security definer set search_path='' as $$
declare n woomi_ops.nodes; enabled boolean; desired jsonb;
begin
 if credential is null or length(credential)<>65 then raise insufficient_privilege; end if;
 select * into n from woomi_ops.nodes where fingerprint=sha256(convert_to(credential,'UTF8')) for update;
 if not found or wg_key is null or wg_key !~ '^[a-zA-Z0-9+/]{43}=$' or owner_pub is null or owner_pub !~ '^[a-zA-Z0-9+/]{43}=$'
    or wg_key<>n.server_key or owner_pub<>n.owner_key then raise insufficient_privilege; end if;
 if n.server_key is null then
   update woomi_ops.nodes set server_key=wg_key,owner_key=owner_pub where server=n.server;
 end if;
 select controlled and plan='FREE' into enabled from alive.servers where id=n.server;
 delete from woomi_ops.peers where server=n.server and (expires<=now() or not alive.valid_session(uid,sid));
 update woomi_ops.peers set applied=coalesce(installed->>slot::text=pub,false)
 where server=n.server and applied is distinct from coalesce(installed->>slot::text=pub,false);
 select coalesce(jsonb_object_agg(slot::text,jsonb_build_array(pub,extract(epoch from expires)::bigint)),'{}'::jsonb)
 into desired from woomi_ops.peers where server=n.server and enabled;
 update alive.servers set available=enabled,checked_at=now()
 where id=n.server and (checked_at is null or checked_at<now()-interval '12 seconds' or available<>enabled);
 return desired;
end $$;
revoke all on all functions in schema woomi_ops from public,anon,authenticated;
grant execute on function woomi_ops.directory to anon,authenticated;
grant execute on function woomi_ops.claim to authenticated;
grant execute on function woomi_ops.sync to anon;
create function public.woomi_nodes() returns jsonb language sql stable security invoker set search_path='' as $$
 select woomi_ops.directory()
$$;
create function public.woomi_free(client_key text) returns jsonb language sql security invoker set search_path='' as $$
 select woomi_ops.claim(client_key)
$$;
create function public.woomi_sync(credential text,wg_key text,owner_pub text,installed jsonb) returns jsonb language sql security invoker set search_path='' as $$
 select woomi_ops.sync(credential,wg_key,owner_pub,installed)
$$;
revoke all on function public.woomi_nodes,public.woomi_free,public.woomi_sync from public,anon,authenticated;
grant execute on function public.woomi_nodes to anon,authenticated;
grant execute on function public.woomi_free to authenticated;
grant execute on function public.woomi_sync to anon;

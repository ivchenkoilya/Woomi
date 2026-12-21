begin;
create schema alive;
revoke all on schema alive from public, anon, authenticated;
create table alive.profiles(
 uid uuid primary key references auth.users on delete cascade,
 joined timestamptz not null default now(), telegram_id bigint unique,
 expiry_notice boolean not null default false
);
create table alive.plans(
 code text primary key check(code in ('FREE','PLUS')),
 minor integer not null check(minor>=0), currency text not null default 'RUB' check(currency='RUB'),
 days integer not null check(days between 1 and 366), devices integer not null check(devices between 1 and 100),
 features jsonb not null default '{}'
);
insert into alive.plans(code,minor,days,devices,features) values
 ('FREE',0,30,1,'{"import":true}'),('PLUS',19900,30,3,'{"auto":true,"statistics":true}');
create table alive.settings(
 singleton boolean primary key default true check(singleton),
 email_ready boolean not null default false, sandbox_ready boolean not null default false
);
insert into alive.settings default values;
create table alive.devices(
 uid uuid not null references alive.profiles on delete cascade,
 id uuid not null, platform text not null check(platform in ('Android','Web','Windows','iOS','Telegram')),
 seen timestamptz not null default now(), primary key(uid,id)
);
create table alive.sessions(
 id uuid primary key, uid uuid not null, device uuid not null, created timestamptz not null default now(),
 foreign key(uid,device) references alive.devices on delete cascade
);
create index session_device on alive.sessions(uid,device);
create table alive.events(
 id bigint generated always as identity primary key, uid uuid not null references alive.profiles on delete cascade,
 kind text not null, platform text not null, at timestamptz not null default now()
);
create index recent_events on alive.events(uid,at desc);
create table alive.subscriptions(
 uid uuid primary key references alive.profiles on delete cascade,
 plan text not null references alive.plans, expires timestamptz not null,
 revoked boolean not null default false
);
create index plan_expiry on alive.subscriptions(plan,expires);
create table alive.payments(
 id uuid primary key default gen_random_uuid(),uid uuid not null references alive.profiles on delete cascade,
 plan text not null references alive.plans, minor int not null check(minor>0),
 currency text not null check(currency='RUB'),days int not null check(days>0),
 provider text not null, invoice text, state text not null default 'pending' check(state in ('pending','paid','refunded','canceled')),
 sandbox boolean not null default true check(sandbox), created timestamptz not null default now(),
 unique(provider,invoice)
);
create index payment_owner on alive.payments(uid,created desc);
create index payment_plan on alive.payments(plan);
create table alive.servers(
 id uuid primary key default gen_random_uuid(), country text not null check(country ~ '^[A-Z]{2}$'),
 city text not null, protocol text not null default 'WireGuard' check(protocol='WireGuard'),
 plan text not null references alive.plans, controlled boolean not null default false,
 available boolean not null default false, load smallint check(load between 0 and 100), checked_at timestamptz
);
create index by_plan on alive.servers(plan);
create table alive.accesses(
 uid uuid not null, device uuid not null, server uuid not null references alive.servers on delete cascade,
 valid_until timestamptz not null, profile text not null check(profile !~* 'privatekey' and length(profile)<65000),
 public_key text not null check(length(public_key)=44),
 primary key(uid,device,server),foreign key(uid,device) references alive.devices on delete cascade
);
create index server_peers on alive.accesses(server,valid_until);
create table alive.promos(
 code text primary key, plan text not null references alive.plans,
 expires timestamptz not null, uses_left integer not null check(uses_left>=0)
);
create index promo_plan on alive.promos(plan);
create table alive.throttle(
 bucket text primary key, since timestamptz not null default now(), hits int not null default 1
);
create index throttle_time on alive.throttle(since);
-- Only Edge Functions have schema access. Additional ownership policies protect future read-only roles.
do $$
declare t text;
begin
 for t in select tablename from pg_tables where schemaname='alive' loop
  execute format('alter table alive.%I enable row level security',t);
  if t in ('profiles','devices','events','sessions','subscriptions','payments') then
   execute format('create policy owner_read on alive.%I for select to authenticated using (uid=(select auth.uid()))',t);
  end if;
 end loop;
end $$;
revoke all on all tables in schema alive from public,anon,authenticated;
grant usage on schema alive to service_role;
grant select,insert,update,delete on all tables in schema alive to service_role;
grant usage on all sequences in schema alive to service_role;

-- The session ID comes from a verified access token, never from a request body.
create function alive.valid_session(u uuid,s uuid) returns boolean language sql
stable security definer set search_path='' as $$
 select exists(select 1 from auth.sessions where id=s and user_id=u and (not_after is null or not_after>now()))
$$;
revoke all on function alive.valid_session from public,anon,authenticated;
grant execute on function alive.valid_session to service_role;

create function alive.hit(k text,span interval,lim int) returns boolean language plpgsql
security invoker set search_path=alive,pg_temp as $$
declare n int;
begin
 insert into throttle as t(bucket) values(k) on conflict(bucket) do update
 set hits=case when t.since<=now()-span then 1 else t.hits+1 end,
 since=case when t.since<=now()-span then now() else t.since end returning hits into n;
 return n<=lim;
end $$;
revoke all on function alive.hit from public,anon,authenticated;
grant execute on function alive.hit to service_role;

create function public.alive_api(op text,p jsonb) returns jsonb
language plpgsql security invoker set search_path=alive,pg_temp as $$
declare
 u uuid:=(p->>'uid')::uuid; s uuid:=(p->>'sid')::uuid; d uuid:=(p->>'device')::uuid;
 platform_name text:=p->>'platform'; sub subscriptions%rowtype; item payments%rowtype;
 tier text:='FREE'; ready boolean; limit_devices int; allowed boolean; body jsonb;
begin
 select email_ready into ready from settings;
 if op='catalog' then
  return jsonb_build_object('ready',ready,'plans',(select jsonb_agg(x order by minor) from plans x),
   'servers',coalesce((select jsonb_agg(jsonb_build_object('id',id,'country',country,'city',city,
    'protocol',protocol,'plan',plan,'available',coalesce(available and checked_at>now()-interval '5 min',false),
    'load',case when checked_at>now()-interval '5 min' then load end)) from servers where controlled),'[]'));
 end if;
 if op in ('send','verify') then
  if not ready then return '"disabled"'; end if;
  delete from throttle where since<now()-interval '1 day';
  allowed:=hit(op||':ip:'||(p->>'ip'),interval '10 min',case when op='send' then 12 else 35 end);
  if not allowed then return '"limited"'; end if;
  if op='send' then
   allowed:=hit('send:'||(p->>'hash'),interval '60 seconds',1);
  else
   allowed:=exists(select 1 from throttle where bucket='send:'||(p->>'hash') and since>now()-interval '300 seconds')
     and hit('verify:'||(p->>'hash'),interval '5 min',5);
  end if;
  return to_jsonb(case when allowed then 'ok' else 'limited' end);
 end if;
 if op='settle' then
  select * into strict item from payments where id=(p->>'order')::uuid for update;
  if item.invoice is null or item.invoice is distinct from p->>'invoice' or item.provider is distinct from p->>'provider'
    or item.minor is distinct from (p->>'minor')::int or item.currency is distinct from p->>'currency'
    or item.sandbox is distinct from (p->>'sandbox')::boolean then raise exception 'invalid payment'; end if;
  if item.state='pending' and p->>'status' in ('paid','canceled','refunded') then
   update payments set state=p->>'status' where id=item.id;
  elsif item.state='paid' and p->>'status'='refunded' then
   update payments set state='refunded' where id=item.id;
  else return '"duplicate"'; end if;
  -- Sandbox orders never grant commercial entitlement.
  if not item.sandbox and p->>'status'='paid' then
   insert into subscriptions as a(uid,plan,expires) values(item.uid,item.plan,now()+make_interval(days=>item.days))
    on conflict(uid) do update set expires=greatest(now(),case when a.revoked then now() else a.expires end)+make_interval(days=>item.days),
    revoked=false,plan=excluded.plan;
  elsif not item.sandbox and item.state='paid' and p->>'status'='refunded' then
   update subscriptions set expires=expires-make_interval(days=>item.days) where uid=item.uid;
   delete from accesses where uid=item.uid;
  end if;
  return '"recorded"';
 end if;
 if not valid_session(u,s) then raise exception 'session expired'; end if;
 if op='login' then
  insert into profiles(uid) values(u) on conflict do nothing;
  insert into devices(uid,id,platform) values(u,d,platform_name) on conflict(uid,id) do update set seen=now();
  insert into sessions(id,uid,device) values(s,u,d);
  insert into events(uid,kind,platform) values(u,'login',platform_name);
 end if;
 select device into strict d from sessions where id=s and uid=u;
 if op in ('local','global','delete') then
  delete from sessions where uid=u and (op<>'local' or id=s);
  insert into events(uid,kind,platform) select u,op,platform from devices where uid=u and id=d;
  return '"ok"';
 end if;
 if op='notice' then update profiles set expiry_notice=(p->>'enabled')::boolean where uid=u; end if;
 update devices set seen=now() where uid=u and id=d;
 select * into sub from subscriptions where uid=u;
 if sub.expires>now() and not sub.revoked then tier:=sub.plan; end if;
 if op='order' and (select sandbox_ready from settings) and exists(select 1 from devices where uid=u and id=d and platform='Web') then
  if not hit('order:'||u,interval '5 min',3) then return null; end if;
  insert into payments(uid,plan,minor,currency,days,provider) select u,code,minor,currency,days,p->>'provider' from plans where code='PLUS' returning * into item;
  return to_jsonb(item);
 elsif op='bind' then
  update payments set invoice=p->>'invoice' where uid=u and id=(p->>'order')::uuid and invoice is null and state='pending';
  return to_jsonb(found);
 elsif op='config' then
  select devices into limit_devices from plans where code=tier;
  if not (d in (select device from accesses where uid=u and valid_until>now() group by device order by min(valid_until),device limit limit_devices)) then return null; end if;
  select jsonb_build_object('profile',a.profile,'until',case when b.plan='PLUS' then least(a.valid_until,sub.expires) else a.valid_until end)
  into body from accesses a join servers b on b.id=a.server where a.uid=u and a.device=d and a.server=(p->>'server')::uuid
    and a.public_key=p->>'publicKey' and a.valid_until>now() and b.controlled and b.available
    and b.checked_at>now()-interval '5 min' and (b.plan='FREE' or b.plan=tier);
  return body;
 end if;
 return jsonb_build_object('plan',tier,'device',d,'expires',sub.expires,'notice',(select expiry_notice from profiles where uid=u),
  'status',case when tier='PLUS' then 'active' when sub.revoked then 'revoked' when sub.expires is not null then 'expired' else 'free' end,
  'devices',coalesce((select jsonb_agg(jsonb_build_object('platform',platform,'seen',seen,'current',id=d) order by seen desc)
   from devices a where uid=u and exists(select 1 from sessions z where z.uid=u and z.device=a.id and valid_session(u,z.id))),'[]'),
  'events',coalesce((select jsonb_agg(e) from (select kind,platform,at from events where uid=u order by at desc limit 30)e),'[]'),
  'payments',coalesce((select jsonb_agg(q) from (select minor,currency,state,created,sandbox from payments where uid=u order by created desc limit 50)q),'[]'));
end $$;
revoke all on function public.alive_api from public,anon,authenticated;
grant execute on function public.alive_api to service_role;
commit;

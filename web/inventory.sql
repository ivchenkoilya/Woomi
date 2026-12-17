-- Run in a dedicated Supabase project. Only a trusted backend calls the RPC.
begin;
create schema if not exists woomi;
revoke all on schema woomi from public, anon, authenticated;
create table if not exists woomi.stock(
  id bigint generated always as identity primary key,
  days int not null check(days in (30,90,360)),
  url text unique not null check(url like 'https://%'),
  enabled boolean not null default true
);
create table if not exists woomi.orders(
  id uuid primary key,
  item bigint references woomi.stock(id),
  owner text, digest text, actor text not null, event text unique,
  method text not null check(method in ('stars','rub')),
  amount integer not null check(amount>0), days integer not null,
  created timestamptz not null default now(), deadline timestamptz not null,
  state text not null default 'pending' check(state in ('pending','expired','paid','cancelled','review','refunded')),
  invoice text unique, precheckout_id text unique, charge text unique,
  check((method='stars' and owner is not null and digest is null) or
        (method='rub' and digest is not null and owner is null)),
  check(state<>'paid' or (item is not null and charge is not null))
);
create unique index if not exists woomi_one_sale on woomi.orders(item) where item is not null;
create index if not exists woomi_reservations on woomi.orders(deadline) where state='pending';
create index if not exists woomi_recent on woomi.orders(actor,created desc);
alter table woomi.stock enable row level security;
alter table woomi.orders enable row level security;
revoke all on all tables in schema woomi from public, anon, authenticated;

create or replace function public.woomi_store(action text,params jsonb)
returns jsonb language plpgsql security definer set search_path = pg_catalog, woomi as $$
declare
  o woomi.orders;
  chosen bigint;
  link text;
  oid uuid := (params->>'id')::uuid;
  ts timestamptz := clock_timestamp();
begin
  if action='reserve' then
    perform pg_advisory_xact_lock(hashtextextended(params->>'actor',0));
    if exists(select from woomi.orders where event=params->>'event') then return null; end if;
    update woomi.orders set state='expired',item=null where state='pending' and deadline<=ts;
    if (select count(*) from woomi.orders where actor=params->>'actor' and created>ts-interval '15 minutes')>=4
       or exists(select from woomi.orders where state='pending' and owner=params->>'owner')
       then return null; end if;
    select s.id into chosen from woomi.stock s where s.days=(params->>'days')::int and s.enabled
        and not exists(select from woomi.orders x where x.item=s.id)
        order by s.id for update of s skip locked limit 1;
    if chosen is null then return null; end if;
    insert into woomi.orders(id,item,owner,digest,actor,event,method,days,amount,deadline)
      values(oid,chosen,params->>'owner',params->>'digest',params->>'actor',params->>'event',
        params->>'method',(params->>'days')::int,(params->>'amount')::int,ts+interval '15 minutes');
    return 'true'::jsonb;
  elsif action='mine' then
    return (select coalesce(jsonb_agg(to_jsonb(k)),'[]'::jsonb) from (
      select id,days,created from woomi.orders where owner=params->>'owner' and state='paid'
      order by created desc limit 10) k);
  elsif action='invoice' then
    select * into o from woomi.orders where invoice=params->>'invoice' and method='rub';
  else
    select * into o from woomi.orders where id=oid for update;
  end if;
  if o.id is null then return null; end if;
  case action
    when 'bind' then
      if o.method<>'rub' or o.state<>'pending' or o.invoice is not null then return null; end if;
      update woomi.orders set invoice=params->>'invoice' where id=oid;
      return 'true'::jsonb;
    when 'authorize' then
      if o.method<>'stars' or o.owner is distinct from params->>'owner' or o.state<>'pending'
        or o.deadline<=ts or o.amount is distinct from (params->>'amount')::int
        or (o.precheckout_id is not null and o.precheckout_id<>params->>'query')
        or not exists(select from woomi.stock where id=o.item and enabled) then return null; end if;
      update woomi.orders set precheckout_id=params->>'query',deadline=ts+interval '15 minutes' where id=oid;
      return 'true'::jsonb;
    when 'paid' then
      if o.method is distinct from params->>'method' or o.owner is distinct from params->>'owner'
        or o.amount is distinct from (params->>'amount')::int or nullif(params->>'charge','') is null
        or (o.method='stars' and o.precheckout_id is null)
        or (o.method='rub' and o.invoice is distinct from params->>'charge') then return null; end if;
      if o.state in ('pending','expired') then
        if not exists(select from woomi.stock where id=o.item and enabled) then
          select s.id into chosen from woomi.stock s where s.days=o.days and s.enabled
            and not exists(select from woomi.orders x where x.item=s.id)
            order by s.id for update of s skip locked limit 1;
        else chosen:=o.item; end if;
        update woomi.orders set item=chosen,charge=params->>'charge',
          state=case when chosen is null then 'review' else 'paid' end where id=oid returning * into o;
      elsif o.charge is distinct from params->>'charge' then return null; end if;
    when 'cancel' then
      if o.state in ('pending','expired') then
        update woomi.orders set state='cancelled',item=null where id=oid returning * into o;
      end if;
    when 'lookup' then
      if o.method<>'rub' or o.digest is distinct from params->>'digest' then return null; end if;
      if o.state='pending' and o.deadline<=ts then
        update woomi.orders set state='expired',item=null where id=oid returning * into o;
      end if;
    when 'key' then
      if o.method<>'stars' or o.owner is distinct from params->>'owner' or o.state<>'paid' then return null; end if;
    when 'invoice' then null;
    else raise exception 'Unknown operation';
  end case;
  if o.state='paid' and action in ('lookup','key','paid') then
    select url into link from woomi.stock where id=o.item and enabled;
    if link is null then o.state:='review'; end if;
  end if;
  return jsonb_build_object('id',o.id,'days',o.days,'amount',o.amount,'invoice',o.invoice,'state',o.state,'url',link);
end
$$;
revoke all on function public.woomi_store(text,jsonb) from public, anon, authenticated;
grant execute on function public.woomi_store(text,jsonb) to service_role;
commit;

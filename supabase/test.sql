-- Isolated test database only. The stub auth schema is created by the runner.
begin;
do $$
declare a uuid:=gen_random_uuid(); b uuid:=gen_random_uuid(); x uuid:=gen_random_uuid(); y uuid:=gen_random_uuid();
 p jsonb; q jsonb; data jsonb; payment jsonb; server_id uuid:=gen_random_uuid();
begin
 assert not has_function_privilege('anon','public.alive_api(text,jsonb)','EXECUTE');
 assert not has_function_privilege('authenticated','public.alive_api(text,jsonb)','EXECUTE');
 assert not has_table_privilege('authenticated','alive.accesses','SELECT');
 assert public.alive_api('send','{}')='"disabled"';
 assert public.alive_api('catalog','{}')->'servers'='[]';
 update alive.settings set email_ready=true,sandbox_ready=true;
 p:='{"ip":"local","hash":"one"}';
 assert public.alive_api('send',p)='"ok"';
 assert public.alive_api('send',p)='"limited"';
 for i in 1..5 loop assert public.alive_api('verify',p)='"ok"'; end loop;
 assert public.alive_api('verify',p)='"limited"';
 update alive.throttle set since=now()-interval '6 min';
 assert public.alive_api('verify',p)='"limited"';
 insert into auth.users values (a),(b);
 insert into auth.sessions(id,user_id) values(x,a),(y,b);
 p:=jsonb_build_object('uid',a,'sid',x,'device',gen_random_uuid(),'platform','Web','provider','yookassa');
 q:=jsonb_build_object('uid',b,'sid',y,'device',gen_random_uuid(),'platform','Android');
 perform public.alive_api('login',p);
 perform public.alive_api('login',q);
 begin
  perform public.alive_api('profile',p||jsonb_build_object('sid',y));
  raise exception 'cross account access';
 exception when raise_exception then if sqlerrm<>'session expired' then raise; end if;
 end;
 insert into alive.servers(id,city,country,plan,controlled,available,checked_at) values(server_id,'test','DE','PLUS',true,true,now());
 insert into alive.accesses values(a,(p->>'device')::uuid,server_id,now()+interval '2 days','test',repeat('a',44));
 p:=p||jsonb_build_object('server',server_id,'publicKey',repeat('a',44));
 assert public.alive_api('config',p) is null;
 insert into alive.subscriptions values(a,'PLUS',now()+interval '1 day',false);
 assert public.alive_api('config',p)->>'profile'='test';
 assert public.alive_api('profile',q)->>'plan'='FREE';
 assert public.alive_api('config',q||jsonb_build_object('server',server_id,'publicKey',repeat('a',44))) is null;
 update alive.subscriptions set expires=now()-interval '1 day';
 assert public.alive_api('config',p) is null;
 data:=public.alive_api('order',p);
 payment:=data||jsonb_build_object('order',data->>'id','invoice','123','status','paid');
 assert public.alive_api('bind',p||payment)='true';
 begin
  perform public.alive_api('settle',payment||'{"minor":1}'::jsonb);
  raise exception 'wrong amount';
 exception when raise_exception then if sqlerrm<>'invalid payment' then raise; end if;
 end;
 assert public.alive_api('settle',payment)='"recorded"';
 assert public.alive_api('settle',payment)='"duplicate"';
 assert public.alive_api('profile',p)->>'plan'='FREE';
 assert public.alive_api('settle',payment||'{"status":"refunded"}'::jsonb)='"recorded"';
 assert public.alive_api('profile',q)->'payments'='[]';
 perform public.alive_api('global',p);
 assert not exists(select 1 from alive.sessions where uid=a);
end $$;
rollback;

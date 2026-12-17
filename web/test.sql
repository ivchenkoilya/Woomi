begin;
insert into woomi.stock(days,url) values (30,'https://test.example/a'),(90,'https://test.example/b');
do $$
declare
  a jsonb:=jsonb_build_object('id',gen_random_uuid(),'actor','x','owner','123','method','stars','amount',150,'days',30,'event','1');
  b jsonb:=jsonb_build_object('id',gen_random_uuid(),'actor','y','digest','ddd','method','rub','amount',499,'days',90);
  c jsonb;
begin
  assert not has_function_privilege('anon','public.woomi_store(text,jsonb)','execute');
  assert public.woomi_store('reserve',a) is not null;
  assert public.woomi_store('reserve',a) is null;
  assert public.woomi_store('reserve',b||'{"days":30}') is null;
  assert public.woomi_store('authorize',a||'{"owner":"234","query":"q"}') is null;
  assert public.woomi_store('authorize',a||'{"query":"q"}') is not null;
  assert public.woomi_store('authorize',a||'{"query":"q2"}') is null;
  assert public.woomi_store('paid',a||'{"charge":"test","amount":42}') is null;
  c:=public.woomi_store('paid',a||'{"charge":"test"}');
  assert c->>'url'='https://test.example/a';
  assert public.woomi_store('paid',a||'{"charge":"test"}')=c;
  assert public.woomi_store('key',a||'{"owner":"234"}') is null;
  assert public.woomi_store('key',a)=c;
  assert jsonb_array_length(public.woomi_store('mine',a))=1;
  assert public.woomi_store('reserve',b) is not null;
  assert public.woomi_store('bind',b||'{"invoice":"p1"}') is not null;
  assert public.woomi_store('lookup',b||'{"digest":"wrong"}') is null;
  assert public.woomi_store('paid',b||'{"charge":"p0"}') is null;
  assert public.woomi_store('paid',b||'{"charge":"p1"}')->>'state'='paid';
  assert public.woomi_store('lookup',b)->>'url'='https://test.example/b';
  assert public.woomi_store('invoice','{"invoice":"p1"}')->>'url' is null;
end
$$;
rollback;

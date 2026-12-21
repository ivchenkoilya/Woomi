import {server} from './serve.mjs'
import test from 'node:test'
import assert from 'node:assert/strict'
import {once} from 'node:events'
test('standalone mode serves the app and denies access to server files',async t=>{
  process.env.PAYMENTS_LIVE='no'
  const s=server().listen(0,'127.0.0.1')
  t.after(()=>s.close())
  await once(s,'listening')
  const call=(path,options)=>fetch('http://127.0.0.1:'+s.address().port+path,options)
  assert.match(await (await call('/')).text(),/WOOMI/)
  assert.equal((await call('/pet.js')).status,200)
  assert.equal((await call('/plush.bin')).headers.get('Content-Type'),'application/octet-stream')
  for(const path of ['/inventory.sql','/.env','/api/checkout.js','/../serve.mjs','/%2e%2e/.env'])
    assert.equal((await call(path)).status,404)
  assert.equal((await call('/api/checkout')).status,404)
  const post=body=>call('/api/id',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)})
  assert.equal((await post({op:'order'})).status,403)
  assert.equal((await post({op:'send'})).status,403)
  assert.equal((await post({op:'settle'})).status,400)
})

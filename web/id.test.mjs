import {test} from 'node:test'
import assert from 'node:assert/strict'
import gateway from './api/id.js'
import {YooSandbox} from '../supabase/functions/woomi-id/payments.ts'

const origin='https://woomi-aura.vercel.app'
async function post(op,fields={},cookie=''){
 const req={method:'POST',headers:{'content-type':'application/json',origin,cookie},body:{op,...fields}}
 const res={headers:{},setHeader(k,v){this.headers[k]=v},status(s){this.code=s;return this},json(x){this.data=x;return this}}
 return gateway(req,res)
}
test('Anonymous profile does not reach the database or accept browser-supplied tokens',async()=>{
 const r=await post('profile',{access:'client'})
 assert.equal(r.code,401)
 assert.equal((await post('config')).code,400)
})
test('Access and rotating refresh credentials only travel in secure cookies',async t=>{
 const calls=[]
 t.mock.method(global,'fetch',async(url,req)=>{
  const body=JSON.parse(req.body)
  calls.push(body)
  return Response.json(body.op==='profile'?{profile:{}}:{access:'access-fixture',refresh:'refresh-fixture',expires:Math.floor(Date.now()/1000)+600,profile:{}})
 })
 const r=await post('verify',{platform:'Android'})
 assert.equal(calls[0].platform,'Web')
 assert.deepEqual(r.data,{profile:{}})
 assert.equal(r.headers['Set-Cookie'].length,2)
 for(const c of r.headers['Set-Cookie'])assert.match(c,/Secure; HttpOnly; SameSite=Strict; Path=\//)
 const refreshed=await post('profile',{},'__Host-woomi-refresh=old')
 assert.equal(calls[1].op,'refresh')
 assert.equal(calls[1].refresh,'old')
 assert.deepEqual(refreshed.data,{profile:{}})
})
test('Payment provider rejects production, forged merchant, currency and partial refunds',async t=>{
 assert.throws(()=>new YooSandbox('shop','live_','https://example.org'))
 const provider=new YooSandbox('shop','test_sandbox','https://example.org')
 const id='9ab3cd00-0000-4000-b000-123456789abc'
 const payment={id,metadata:{order:'order'},status:'succeeded',paid:true,test:true,amount:{currency:'RUB',value:'199.00'},recipient:{account_id:'shop'}}
 let data=payment
 t.mock.method(global,'fetch',async url=>Response.json(url.includes('refunds/')?{id,status:'succeeded',payment_id:id}:data))
 const event={event:'payment.succeeded',object:{id}}
 const r=await provider.verify(event)
 assert.equal(r.minor,19900)
 for(const bad of [{test:false},{recipient:{account_id:'other'}},{amount:{currency:'EUR',value:'199.00'}}]){
  data={...payment,...bad}
  await assert.rejects(provider.verify(event))
 }
 data={...payment,refunded_amount:{currency:'RUB',value:'1.00'}}
 await assert.rejects(provider.verify({...event,event:'refund.succeeded'}))
})

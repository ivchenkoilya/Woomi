import test from 'node:test'
import assert from 'node:assert/strict'
import handler from './legacy/checkout.js'
import {randomUUID} from 'node:crypto'

const origin='https://woomi.example', secret='t'.repeat(44)
const owner=731, id=randomUUID(), invoice=randomUUID()
const payment={id,invoice,amount:199,state:'pending'}
const tg={chat:{type:'private',id:owner},from:{id:owner}}
const pmt={id:invoice,metadata:{order:id},amount:{currency:'RUB',value:'199.00'},test:false,paid:true,
  recipient:{account_id:'333'},status:'succeeded',confirmation:{confirmation_url:origin+'/pay'}}
const calls=[]
let handle
global.fetch=async (url,options)=>{
  const data=options.body?JSON.parse(options.body):null
  calls.push({url,data})
  const payload=await handle(url,data)
  return {ok:true,json:async()=>payload}
}
const cb=(a,body,headers={})=>{
  const res={setHeader(){},status(code){this.code=code;return this},json(obj){return {code:this.code,obj}}}
  return handler({method:a==='catalog'?'GET':'POST',query:{a},headers:{'content-type':'application/json',origin,...headers},body},res)
}
const event=body=>cb('telegram',body,{'x-telegram-bot-api-secret-token':secret})
Object.assign(process.env,{PUBLIC_ORIGIN:origin,TERMS_URL:origin+'/terms',SUPPORT_URL:origin+'/support',
  SUPABASE_URL:origin,SUPABASE_SERVICE_ROLE_KEY:'fake',YOOKASSA_SHOP_ID:'333',YOOKASSA_SECRET:'test',
  TELEGRAM_BOT_NAME:'test_woomi_bot',TELEGRAM_BOT_TOKEN:'test',TELEGRAM_WEBHOOK_SECRET:secret,
  PAYMENTS_LIVE:'no'})
test('preview never reserves or charges, webhook requires a secret',async()=>{
  const {obj}=await cb('catalog')
  assert.equal(obj.stars,false);assert.equal(obj.rub,false)
  assert.equal((await cb('create',{method:'rub',plan:0})).code,403)
  assert.equal((await cb('telegram',{})).code,403)
  assert.equal(calls.length,0)
})
test('bot menu and deep link in private chat only',async()=>{
  process.env.PAYMENTS_LIVE='yes'
  handle=()=>({ok:true,result:true})
  await event({message:{...tg,text:'/start plan_1'}})
  assert.match(calls.at(-1).data.text,/375/)
  const n=calls.length
  await event({message:{...tg,chat:{type:'group',id:owner},text:'/my'}})
  assert.equal(calls.length,n)
})
test('Stars amount from server and user binding for checkout',async()=>{
  handle=(_,body)=>body.action==='reserve'?true:body.action==='authorize'?false:{ok:true,result:true}
  await event({callback_query:{from:tg.from,id:'77',message:tg,data:'confirm_0'},update_id:32})
  const submitted=calls.at(-1).data
  assert.equal(submitted.currency,'XTR');assert.equal(submitted.prices[0].amount,150)
  assert.equal(submitted.provider_token,'')
  await event({pre_checkout_query:{currency:'XTR',from:tg.from,id:'1',invoice_payload:submitted.payload,total_amount:5}})
  assert.equal(calls.at(-1).data.ok,false)
  assert.equal(calls.at(-2).data.params.owner,String(owner))
})
test('successful_payment delivers only the database-issued URL to the payer',async()=>{
  handle=(_,body)=>body.action==='paid'?{id,state:'paid',days:30,url:origin+'/access'}:{ok:true,result:true}
  await event({message:{...tg,successful_payment:{invoice_payload:id,currency:'XTR',total_amount:150,telegram_payment_charge_id:'abc'}}})
  assert.equal(calls.at(-2).data.params.charge,'abc')
  assert.equal(calls.at(-1).data.chat_id,owner)
  assert.equal(calls.at(-1).data.protect_content,true)
  assert.match(calls.at(-1).data.text,/access/)
})
test('website creation rejects bad origins, untrusted plans, arbitrary prices',async()=>{
  const create={plan:0,method:'rub',amount:1}
  assert.equal((await cb('create',create,{origin:'https://other.example'})).code,403)
  assert.equal((await cb('create',{...create,plan:'0'})).code,409)
  handle=(u)=>u.includes('yookassa')?pmt:true
  let r=await cb('create',create)
  assert.equal(r.code,200);assert.equal(r.obj.token.length,64)
  assert.equal(calls.at(-2).data.amount.value,'199.00')
})
test('forged success, wrong merchant, test flag, currency and sum cannot release stock',async()=>{
  for(const invalid of [{paid:false},{amount:{currency:'RUB',value:'2.00'}},{recipient:{account_id:'123'}},{test:true},{metadata:{order:invoice}},{amount:{value:'199.00',currency:'USD'}}]){
    calls.length=0
    handle=(u)=>u.includes('yookassa')?{...pmt,...invalid}:payment
    await cb('yoo',{object:{id:invoice,paid:true},event:'payment.succeeded'})
    assert(!calls.some(c=>c.data?.action==='paid'))
  }
})
test('status needs the order token, verifies provider before returning a link',async()=>{
  assert.equal((await cb('status',{id})).code,404)
  handle=(u,d)=>u.includes('yookassa')?pmt:d.action==='lookup'?payment:{state:'paid',url:origin+'/key'}
  const r=await cb('status',{id,token:'a'.repeat(64)})
  assert.equal(r.obj.url,origin+'/key')
  assert.equal(calls.at(-1).data.params.charge,invoice)
})

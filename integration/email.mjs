// Local-only integration test. No CLI linkage, external SMTP, tokens or supplied email addresses.
import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {setTimeout as wait} from 'node:timers/promises'
import {server} from '../web/serve.mjs'
const sql=query=>execFileSync('docker',['exec','supabase_db_woomi','psql','-U','postgres','-d','postgres','-v','ON_ERROR_STOP=1','-Atc',query]).toString().trim()
const endpoint='http://127.0.0.1:54321/functions/v1/woomi-id'
const mail='http://127.0.0.1:54324/api/v1/'
const origin='http://127.0.0.1:31487'
process.env.PUBLIC_ORIGIN=origin
const request=globalThis.fetch
globalThis.fetch=(url,opts)=>{
  const local=String(url).replace(/^https:\/\/[a-z]+\.supabase\.co\/functions\/v1\/woomi-id$/,endpoint)
  assert.equal(new URL(local).hostname,'127.0.0.1')
  return request(local,{...opts,redirect:'error'})
}
const site=server()
await new Promise(resolve=>site.listen(31487,'127.0.0.1',resolve))
let cookies=''
const post=async(op,data={},status=200,token='',browser=false)=>{
  const r=await fetch(browser?origin+'/api/id':endpoint,{method:'POST',
    headers:{origin,'content-type':'application/json',...(browser?{cookie:cookies}:{}),...(token?{authorization:'Bearer '+token}:{})},
    body:JSON.stringify({op,...data})})
  if(browser&&r.headers.has('set-cookie')){
    const pair=r.headers.getSetCookie()
    assert.ok(pair.length===2&&pair.every(v=>v.includes('HttpOnly')&&v.includes('Secure')))
    cookies=pair.map(v=>v.split(';')[0]).join('; ')
  }
  assert.equal(r.status,status,op+' HTTP '+r.status)
  const result=await r.json()
  if(browser)assert.ok(!result.access&&!result.refresh)
  return result
}
const web=(op,data={},status=200)=>post(op,data,status,'',true)
const used=new Set()
async function received(email){
  for(let i=0;i<24;i++){
    await wait(500)
    const messages=await (await fetch(mail+'messages')).json()
    for(const item of messages.messages){
      if(used.has(item.ID)||item.To[0].Address!==email)continue
      used.add(item.ID)
      const msg=await (await fetch(mail+'message/'+item.ID)).json()
      assert.equal(msg.Subject,'Ваш код входа в WOOMI')
      const otp=msg.HTML.match(/>\s*(\d{6})\s*</)
      assert.ok(otp,'missing six-digit OTP')
      return otp[1]
    }
  }
  throw Error('mail was not delivered to loopback')
}
const email='first@example.test',device=crypto.randomUUID()
const input={email,device,platform:'Android'}
try{
  assert.equal((await post('catalog')).ready,false)
  await post('send',{email},503)
  sql('update alive.settings set email_ready=true')
  await post('send',{email})
  const started=Date.now()
  const code=await received(email)
  await post('send',{email},429)
  const wrong=String((Number(code)+1)%1000000).padStart(6,'0')
  await post('verify',{...input,code:wrong},400)
  const session=await post('verify',{...input,code})
  assert.equal(session.profile.email,email)
  assert.equal(session.profile.plan,'FREE')
  assert.ok(session.access&&session.refresh)
  await post('verify',{...input,code},400)
  const fresh=await post('refresh',{refresh:session.refresh})
  assert.equal(fresh.profile.device,device)
  console.log('Registration, real OTP, resend protection, wrong code, single use and refresh passed')
  // Isolated Supabase only. Test post-login grants, peer acknowledgment and revocation.
  const pin=crypto.randomUUID().replaceAll('-','')+crypto.randomUUID().replaceAll('-','')+'x'
  const key=()=>Buffer.from(crypto.getRandomValues(new Uint8Array(32))).toString('base64')
  const pub=key(), serverKey=key(), ownerKey=key()
  const {sub,session_id}=JSON.parse(Buffer.from(fresh.access.split('.')[1],'base64url'))
  const claim=client=>JSON.parse(sql(`set role authenticated;
    set request.jwt.claims='${JSON.stringify({sub,session_id})}';
    select public.woomi_free('${client}')`).split('\n').at(-1))
  const sync=(installed={},credential=pin)=>JSON.parse(sql(`set role anon;
    select public.woomi_sync('${credential}','${serverKey}','${ownerKey}','${JSON.stringify(installed)}')`).split('\n').at(-1))
  sql(`with f as (insert into alive.servers(country,city,controlled,plan)
       values ('FI','Helsinki',true,'FREE') returning id)
       insert into woomi_ops.nodes(server,endpoint,fingerprint)
       select id,'2.26.87.140',sha256(convert_to('${pin}','UTF8')) from f`)
  assert.equal(sql("select has_function_privilege('anon','public.woomi_free(text)','execute')"),'f')
  assert.equal(claim(pub).state,'offline')
  assert.throws(()=>sync({},'x'.repeat(65)))
  assert.deepEqual(sync(),{})
  assert.equal(claim(ownerKey).state,'invalid')
  assert.equal(claim(pub).state,'pending')
  assert.equal(sync()['3'][0],pub)
  assert.equal(claim(pub).state,'pending')
  sync({'3':pub})
  const ready=claim(pub)
  assert.equal(ready.state,'ready')
  assert.equal(ready.device,device)
  assert.equal(ready.server_key,serverKey)
  assert.equal(ready.slot,3)
  assert.equal(claim(key()).state,'limit')
  console.log('FREE enrollment, isolated credentials and applied peer checks passed')
  const other='second@example.test'
  await post('send',{email:other})
  const expired=await received(other)
  sql("update auth.users set confirmation_sent_at=now()-interval '6 minutes' where email='second@example.test'")
  await post('verify',{...input,email:other,code:expired},400)
  console.log('Expired confirmation rejected by Auth')
  await wait(Math.max(100,63000-(Date.now()-started)))
  await web('send',{email})
  const login=await web('verify',{email,device:crypto.randomUUID(),code:await received(email)})
  assert.equal(login.profile.devices.length,2)
  assert.equal(sql("select count(*) from auth.users where email='first@example.test'"),'1')
  await web('notice',{enabled:true})
  const p=(await post('profile',{},200,fresh.access)).profile
  assert.equal(p.notice,true)
  assert.equal(p.devices.length,2)
  assert.equal((await web('profile')).profile.plan,p.plan)
  console.log('Existing user, two devices, HttpOnly cookies and cross-session sync passed')
  await web('global')
  await web('profile',{},401)
  await post('profile',{},401,fresh.access)
  assert.deepEqual(sync({'3':pub}),{})
  console.log('Global logout and FREE revocation passed')
}finally{site.close()}

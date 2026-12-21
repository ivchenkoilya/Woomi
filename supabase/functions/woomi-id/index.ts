import {YooSandbox} from './payments.ts'
const env=(k:string)=>Deno.env.get(k)||''
const project=env('SUPABASE_URL')
const admin=env('SUPABASE_SERVICE_ROLE_KEY')
const anon=env('SUPABASE_ANON_KEY')
const uuid=/^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i
const json=(body:unknown,status=200)=>Response.json(body,{status,headers:{'Cache-Control':'private, no-store'}})
const failure=(status=400,error='invalid')=>json({error},status)
const provider=()=>new YooSandbox(env('YOO_TEST_SHOP'),env('YOO_TEST_SECRET'),env('SITE_ORIGIN'))
async function hash(value:string){
  const digest=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(value))
  return Array.from(new Uint8Array(digest),b=>b.toString(16).padStart(2,'0')).join('')
}
async function request(path:string,method:string,body?:unknown,token=admin,key=admin){
  const res=await fetch(project+path,{method,redirect:'error',signal:AbortSignal.timeout(8500),
    headers:{apikey:key,Authorization:'Bearer '+token,'Content-Type':'application/json'},
    body:body===undefined?undefined:JSON.stringify(body)})
  if(!res.ok){
    if(path==='/rest/v1/rpc/alive_api'&&res.status===400){
      const problem=await res.json().catch(()=>null)
      if(problem?.message==='session expired'||problem?.code==='P0002')throw 401
    }
    throw res.status
  }
  return res.status===204?{}:JSON.parse((await res.text())||'{}')
}
const rpc=(op:string,p:object={})=>request('/rest/v1/rpc/alive_api','POST',{op,p})
const auth=(path:string,p:object)=>request('/auth/v1/'+path,'POST',p,anon,anon)
function claims(jwt:string){
  const payload=jwt.split('.')[1].replaceAll('-','+').replaceAll('_','/')
  return JSON.parse(atob(payload.padEnd(Math.ceil(payload.length/4)*4,'=')))
}
Deno.serve(async req=>{
  if(req.method!=='POST'||!req.headers.get('content-type')?.startsWith('application/json'))return failure(405)
  try{
    const raw=await req.text()
    if(raw.length>16384)return failure(413)
    const b=JSON.parse(raw)
    const op=b.op
    if(new URL(req.url).pathname.endsWith('/webhook')){
      await rpc('settle',await provider().verify(b))
      return json({ok:true})
    }
    if(op==='catalog')return json(await rpc(op))
    const email=String(b.email||'').trim().toLowerCase()
    let session
    if(op==='send'||op==='verify'){
      if(email.length>254||!(/^[^\s@]+@[^\s@]+\.[^\s@]+$/).test(email))return failure()
      if(op==='verify'&&(!/^\d{6}$/.test(b.code)||!uuid.test(b.device)||!['Web','Android'].includes(b.platform)))return failure()
      const ip=req.headers.get('cf-connecting-ip')||req.headers.get('x-forwarded-for')?.split(',')[0]||'shared'
      const gate=await rpc(op,{ip:await hash(ip+admin),hash:await hash(email+admin)})
      if(gate==='disabled')return failure(503,'smtp_off')
      if(gate!=='ok')return failure(429,'limited')
      if(op==='send'){
        await auth('otp',{email,create_user:true})
        return json({ok:true})
      }
      try{session=await auth('verify',{email,token:b.code,type:'email'})}
      catch(status){if([400,401,403,422].includes(Number(status)))return failure(400);throw status}
    }else if(op==='refresh'){
      if(!b.refresh)return failure(401)
      session=await auth('token?grant_type=refresh_token',{refresh_token:b.refresh})
    }else if(!['profile','notice','config','local','global','delete','order'].includes(op))return failure()
    const token=session?.access_token||req.headers.get('authorization')?.match(/^Bearer ([^ ]+)$/)?.[1]
    if(!token)return failure(401)
    // Verify the complete credential with Auth before reading the session claim.
    const user=await request('/auth/v1/user','GET',undefined,token,anon)
    const sid=claims(token).session_id
    if(!uuid.test(user.id)||!uuid.test(sid)||!user.email_confirmed_at)return failure(401)
    const owner={uid:user.id,sid}
    if(['local','global','delete'].includes(op)){
      if(op==='delete' && b.confirm!==user.email)return failure(403)
      await rpc(op,owner)
      await request('/auth/v1/logout?scope='+(op==='local'?'local':'global'),'POST',undefined,token,anon)
      if(op==='delete')await request('/auth/v1/admin/users/'+user.id,'DELETE')
      return json({ok:true})
    }
    if(op==='order'){
      const pay=provider()
      const order=await rpc('order',{...owner,provider:'yookassa'})
      if(!order?.id)return failure(403)
      const payment=await pay.create(order,b.method)
      if(!await rpc('bind',{...owner,order:order.id,invoice:payment.invoice}))throw Error()
      return json({redirect:payment.redirect})
    }
    if(op==='config'){
      if(!uuid.test(b.server)||typeof b.publicKey!=='string')return failure()
      const config=await rpc(op,{...owner,server:b.server,publicKey:b.publicKey})
      return config?json(config):failure(403,'no_access')
    }
    const profile=await rpc(op==='verify'?'login':op==='notice'?'notice':'profile',
      {...owner,...(op==='verify'?{device:b.device,platform:b.platform}:{}),enabled:b.enabled===true})
    return json({profile:{...profile,email:user.email,created:user.created_at},
      ...(session?{access:session.access_token,refresh:session.refresh_token,expires:session.expires_at}:{})})
  }catch(e){
    if(e===429)return failure(429,'limited')
    if(e===401||e===403)return failure(401)
    if(e===400||e===422)return failure(400)
    return failure(503,'unavailable')
  }
})

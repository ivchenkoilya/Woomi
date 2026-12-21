// The browser never gets a refresh token in JavaScript or localStorage.
const backend='https://zxwdodxtyineutmmwqfo.supabase.co/functions/v1/woomi-id'
const cookie=(key,value,ttl)=>'__Host-woomi-'+key+'='+encodeURIComponent(value)+'; Max-Age='+ttl+'; Secure; HttpOnly; SameSite=Strict; Path=/'
export default async function handler(req,res){
  res.setHeader('Cache-Control','private, no-store')
  const end=(status,error)=>res.status(status).json({error})
  const {op,email,code,device,confirm,enabled,method}=req.body||{}
  if(req.method!=='POST'||!req.headers['content-type']?.startsWith('application/json'))return end(405,'method')
  if(!['catalog','send','verify','profile','notice','local','global','delete','order'].includes(op))return end(400,'invalid')
  const origin=process.env.PUBLIC_ORIGIN||'https://woomi-aura.vercel.app'
  if(op!=='catalog'&&req.headers.origin!==origin)return end(403,'origin')
  const cookies=Object.fromEntries((req.headers.cookie||'').split(/; */).map(s=>[s.split('=')[0],s.slice(s.indexOf('=')+1)]))
  const remove=()=>res.setHeader('Set-Cookie',[cookie('access','',0),cookie('refresh','',0)])
  try{
    let token=decodeURIComponent(cookies['__Host-woomi-access']||'')
    const refresh=decodeURIComponent(cookies['__Host-woomi-refresh']||'')
    async function send(data){
      const r=await fetch(backend,{method:'POST',redirect:'error',signal:AbortSignal.timeout(12500),
        headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},
        body:JSON.stringify(data)})
      const body=await r.json()
      if(body.access&&body.refresh){
        token=body.access
        const ttl=Math.max(1,Math.min(3600,body.expires-Math.floor(Date.now()/1000)-90))
        res.setHeader('Set-Cookie',[cookie('access',token,ttl),cookie('refresh',body.refresh,2592000)])
      }
      delete body.refresh;delete body.access;delete body.expires
      return {body,status:r.status}
    }
    if(!['catalog','send','verify'].includes(op)&&!token){
      if(!refresh)return end(401,'session')
      const refreshed=await send({op:'refresh',refresh})
      if(refreshed.status!==200){
        if([400,401,403].includes(refreshed.status))remove()
        return end(refreshed.status,'session')
      }
      if(op==='profile')return res.status(200).json(refreshed.body)
    }
    const r=await send({op,platform:'Web',device,email,code,confirm,enabled,method})
    if((r.status===200&&['local','global','delete'].includes(op))||r.status===401)remove()
    return res.status(r.status).json(r.body)
  }catch{return end(503,'offline')}
}

// Optional Node 24 adapter. Bind only on loopback behind a trusted TLS terminator.
import {createServer} from 'node:http'
import {readFile} from 'node:fs/promises'
import {fileURLToPath} from 'node:url'
import {resolve} from 'node:path'
import handler from './api/id.js'
const headers=JSON.parse(await readFile(new URL('./vercel.json',import.meta.url))).headers[0].headers
const types={html:'text/html; charset=utf-8',js:'text/javascript; charset=utf-8',css:'text/css; charset=utf-8',
  txt:'text/plain; charset=utf-8',mp4:'video/mp4',woff:'font/woff',webp:'image/webp',png:'image/png',svg:'image/svg+xml',bin:'application/octet-stream'}
export function server(){
  return createServer({requestTimeout:15000,headersTimeout:12000},async(req,res)=>{
    for(const h of headers)res.setHeader(h.key,h.value)
    res.setHeader('Cache-Control','no-store')
    const stop=code=>{res.writeHead(code);res.end()}
    try{
      const u=new URL(req.url,'http://127.0.0.1')
      if(u.pathname==='/api/id'){
        if(!['GET','POST'].includes(req.method))return stop(405)
        const parts=[]
        let size=0
        for await(const part of req){
          size+=part.length
          if(size>65536)return stop(413)
          parts.push(part)
        }
        try{req.body=size?JSON.parse(Buffer.concat(parts)):null}catch{return stop(400)}
        req.query={a:u.searchParams.get('a')}
        delete req.headers['x-vercel-forwarded-for']
        res.status=code=>{res.statusCode=code;return res}
        res.json=value=>{res.setHeader('Content-Type','application/json');res.end(JSON.stringify(value))}
        await handler(req,res)
        return
      }
      if(!['GET','HEAD'].includes(req.method))return stop(405)
      const path=u.pathname==='/'?'/index.html':u.pathname
      if(!/^\/(guide\/)?[a-zA-Z0-9_-]+\.(js|css|html|txt|svg|woff|mp4|webp|png|bin)$/.test(path))return stop(404)
      const data=await readFile(new URL('./public'+path,import.meta.url))
      res.setHeader('Content-Type',types[path.split('.').pop()])
      res.setHeader('Content-Length',data.length)
      res.setHeader('Cache-Control','no-cache')
      res.end(req.method==='HEAD'?undefined:data)
    }catch{if(!res.headersSent)stop(404);else res.end()}
  })
}
if(process.argv[1] && resolve(process.argv[1])===fileURLToPath(import.meta.url)){
  server().listen(Number(process.env.PORT||3000),'127.0.0.1')
}

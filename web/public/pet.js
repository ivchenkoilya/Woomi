// Shared Android geometry and materials, with an independent, event-driven web rig.
import {vert,frag} from './shaders.js'
const pet=document.querySelector('.pet'), canvas=pet.querySelector('canvas')
const {sin,cos,hypot,min,max,PI,exp,random}=Math, clamp=x=>max(-1,min(1,x))
const add=(a,b)=>[a[0]+b[0],a[1]+b[1],a[2]+b[2]]
const mul=(a,k)=>[a[0]*k,a[1]*k,a[2]*k]
const sub=(a,b)=>add(a,mul(b,-1)), lerp=(a,b,t)=>add(a,mul(sub(b,a),t))
const unit=a=>mul(a,1/(hypot(...a)||1))
const cross=([x,y,z],[i,j,k])=>[y*k-z*j,z*i-x*k,x*j-y*i]
class Frame{
 constructor(x=[1,0,0],y=[0,1,0],z=[0,0,1],p=[0,0,0]){Object.assign(this,{x,y,z,p})}
 rot([x,y,z]){return add(add(mul(this.x,x),mul(this.y,y)),mul(this.z,z))}
 at(a){return add(this.rot(a),this.p)}
 move(...a){return new Frame(this.x,this.y,this.z,this.at(a))}
 scale(x,y,z){return new Frame(mul(this.x,x),mul(this.y,y),mul(this.z,z),this.p)}
 rz(a){return new Frame(this.rot([cos(a),sin(a),0]),this.rot([-sin(a),cos(a),0]),this.z,this.p)}
 ry(a){return new Frame(this.rot([cos(a),0,-sin(a)]),this.y,this.rot([sin(a),0,cos(a)]),this.p)}
 rx(a){return new Frame(this.x,this.rot([0,cos(a),sin(a)]),this.rot([0,-sin(a),cos(a)]),this.p)}
}
function fibreTexture(gl){
 // A fine nap survives the smaller browser canvas without bold knitted bands.
 const N=512,data=new Uint8ClampedArray(N*N)
 for(let y=0,k=0;y<N;y++)for(let x=0;x<N;x++){
   const u=2*PI*x/N,v=2*PI*y/N
   const wool=12*sin(4*u+11*v+sin(17*u+v))+8*cos(16*u-13*v+cos(11*u))
   data[k++]=119+wool+8*cos(89*v+2.2*sin(47*u))+76*(random()-.5)
 }
 for(let i=0;i<34000;i++){
   const x=random()*N,y=random()*N,slope=random()-.5,length=2+random()*6
   const tone=83*(random()-.5)
   for(let j=0;j<length;j++)data[((y+j)&511)*N+((x+j*slope)&511)]+=tone*sin(PI*j/length)
 }
 gl.bindTexture(gl.TEXTURE_2D,gl.createTexture())
 gl.texImage2D(gl.TEXTURE_2D,0,gl.R8,N,N,0,gl.RED,gl.UNSIGNED_BYTE,data)
 gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR_MIPMAP_LINEAR)
 gl.generateMipmap(gl.TEXTURE_2D)
}
function grid(gl,raw,pos){
 const [m,n,f,l]=raw.subarray(pos.i,pos.i+=4), N=(m+1)*(n+1),len=l/16000
 const tufts=Math.floor(f*.68), data=new Float32Array((N+tufts*3)*10)
 for(let i=0;i<N*10;i++) data[i]=raw[pos.i++]/16000
 const ix=new Uint16Array(6*m*n+tufts*3)
 let j=0
 for(let b=0;b<n;b++)for(let a=0;a<m;a++){
   const i=b*(m+1)+a, k=i+m+1
   ix.set([i,i+1,k,k,i+1,k+1],j);j+=6
 }
 // Loose fibres follow hood morph, including during touch.
 for(let i=0;i<tufts;i++){
   const q=3*Math.floor(random()*2*m*n),a=ix[q]*10,b=ix[q+1]*10,c=ix[q+2]*10
   let s=random(),t=random()
   if(s+t>1){s=1-s;t=1-t}
   const coord=k=>data[a+k]*(1-s-t)+data[b+k]*s+data[c+k]*t
   const vec=k=>[coord(k),coord(k+1),coord(k+2)]
   const p=vec(0),v=unit(vec(3)),d=vec(7),r=[random()-.5,random()-.77,random()-.5]
   const w=mul(unit(cross(v,r)),len*(.029+.053*random())),tip=add(p,mul(add(v,r),(.29+.68*random())*len))
   const k=N+i*3,tone=coord(6)*(.72+.47*random())
   ix.set([k,k+1,k+2],j);j+=3
   data.set([...sub(p,w),...v,tone,...d,...add(p,w),...v,tone,...d,...tip,...unit(add(v,mul(r,.36))),tone*1.12,...d],k*10)
 }
 const vao=gl.createVertexArray()
 gl.bindVertexArray(vao)
 for(const [target,buf] of [[gl.ARRAY_BUFFER,data],[gl.ELEMENT_ARRAY_BUFFER,ix]]){
   gl.bindBuffer(target,gl.createBuffer());gl.bufferData(target,buf,gl.STATIC_DRAW)
 }
 for(let i=0;i<4;i++){gl.enableVertexAttribArray(i);gl.vertexAttribPointer(i,i===2?1:3,gl.FLOAT,false,40,[0,12,24,28][i])}
 return {vao,count:ix.length}
}
async function stage(gl){
 const r=await fetch('/plush.bin')
 if(!r.ok)throw Error('geometry')
 const buf=await new Response(r.body.pipeThrough(new DecompressionStream('gzip'))).arrayBuffer()
 const raw=new Int16Array(buf),pos={i:24},pins=new Float32Array(buf,0,12)
 const prog=gl.createProgram()
 for(const [type,src] of [[gl.VERTEX_SHADER,vert],[gl.FRAGMENT_SHADER,frag]]){
   const shader=gl.createShader(type);gl.shaderSource(shader,src);gl.compileShader(shader)
   if(!gl.getShaderParameter(shader,gl.COMPILE_STATUS))throw Error(gl.getShaderInfoLog(shader))
   gl.attachShader(prog,shader)
 }
 gl.linkProgram(prog)
 if(!gl.getProgramParameter(prog,gl.LINK_STATUS))throw Error(gl.getProgramInfoLog(prog))
 gl.useProgram(prog);gl.enable(gl.DEPTH_TEST);gl.depthFunc(gl.LEQUAL);fibreTexture(gl)
 const meshes=[]
 for(let i=0;i<12;i++){
   if(i===4||i===6||i===7)await new Promise(r=>requestAnimationFrame(r))
   meshes.push(grid(gl,raw,pos))
 }
 const [orb,plain,ring,mitten,face,foot,hood,body,sleeve,cuff,tassel,cord]=meshes
 const loc=k=>gl.getUniformLocation(prog,k)
 const tr=loc('tr'),dye=loc('dye'),closing=loc('morph'),path=loc('path[0]'),view=loc('view')
 const red=[1,.337,.082],fur=[.113,.091,.109],cream=[1,.906,.757],origin=new Frame()
 function draw(mesh,f,c,material=1,morph=0){
   gl.uniformMatrix4fv(tr,false,[...f.x,0,...f.y,0,...f.z,0,...f.p,1])
   gl.uniform4f(dye,...c,material);gl.uniform1f(closing,morph)
   gl.bindVertexArray(mesh.vao);gl.drawElements(gl.TRIANGLES,mesh.count,gl.UNSIGNED_SHORT,0)
 }
 function rope(f,...points){gl.uniform3fv(path,points.flat());draw(cord,f,cream,6)}
 return (t,yaw,tilt,ex,ey,blink,wave,snug,jump)=>{
   const w=canvas.width,h=canvas.height,u=min(w/2.95,h/3.84)
   gl.viewport(0,0,w,h);gl.clear(gl.COLOR_BUFFER_BIT|gl.DEPTH_BUFFER_BIT)
   gl.uniform2f(view,2*u/w,2*u/h)
   const breath=sin(t*1.44+.23*sin(.71*t)),twist=sin(.936*t)+.18*sin(2.07*t)
   const root=origin.move(0,-.069+.105*jump+.051*breath,0).ry(yaw).rz(-sin(yaw)*.034+.04*wave)
   const chest=root.move(0,-1.29,0).scale(1,1+breath*.025+jump*.012,1).move(0,1.29,0)
   const align=f=>f.move(0,.472,.015).rz(tilt+.106*wave+.022*twist-.021).ry(.085*ex).rx(ey*-.078+.12*snug)
   const head=align(chest),collar=align(origin)
   draw(body,chest,red)
   const pocket=chest.move(0,-.791,.699)
   draw(orb,pocket.scale(.495,.241,.129),[.86,.176,.052])
   draw(orb,pocket.move(0,.019,.007).scale(.493,.224,.132),red)
   const badge=pocket.move(0,-.013,.139)
   draw(orb,badge.scale(.119,.119,.027),cream,7)
   draw(ring,badge.scale(.115,.115,.067),[.97,.57,.228],5)
   draw(sleeve,head.move(0,-.19,-.187).scale(.969,.734,.668),red)
   draw(face,head.move(0,-.013,.04).scale(.906,.767,.705),fur,2)
   draw(hood,head,red,1,snug)
   for(const s of [-1,1]){
     const boot=root.move(s*.521,-1.168+.029*sin(t*2.1+s),.54).rz(-s*.33+.051*twist)
     draw(foot,boot.scale(.309,.357,.351),fur,2)
     const pad=[.293,.199,.202]
     draw(orb,boot.move(0,-.067,.328).scale(.135,.102,.038),pad,2)
     for(let toe=-1;toe<=1;toe++)draw(orb,boot.move(.113*toe,.102-.039*Math.abs(toe),.316).rz(-toe*.3).scale(.045,.059,.028),pad,2)
     if(blink>.84){
       for(let j=-4;j<=4;j++)draw(plain,head.move(s*(.244-.093*snug)+j*.042,-.075-.042*snug+.0027*j*j,.774).scale(.033,.014,.025),[.875,.72,.65],0)
     }else{
     const eye=head.move(s*(.244-.093*snug),-.044-.042*snug,.76).ry(s*.163)
       .scale(1-.372*snug,(1-.452*snug)*(1-.936*blink),1-.251*snug)
     draw(orb,eye.move(0,0,-.051).scale(.228,.255,.16),[.054,.032,.037],0)
     draw(orb,eye.scale(.21,.239,.183),[1,.932,.815],0)
     const iris=eye.ry(ex*.36-s*.296).rx(-.08-ey*.38).move(0,0,.165)
     draw(orb,iris.scale(.128,.146,.053),[.063,.045,.059],3)
     draw(plain,iris.move(-.032,.05,.046).scale(.034,.034,.012),[1,.994,.95],4)
     draw(plain,iris.move(.038,.006,.049).scale(.01,.009,.005),[.84,.81,.82],4)
     }
     const pin=s>0?6:0,p=add(pins.subarray(pin,pin+3),mul(pins.subarray(pin+3,pin+6),snug))
     const socket=head.move(...p).rx(.19)
     draw(plain,socket.move(0,0,.005).scale(.079,.078,.025),[.57,.102,.024])
     draw(ring,socket.move(0,0,.024).scale(.052,.052,.058),[.975,.647,.285],5)
     draw(plain,socket.move(0,0,.026).scale(.044,.044,.007),[.107,.037,.024],0)
     const start=collar.at(add(p,[0,0,.03])),hi=s>0?wave:0
     const grip=[s*(.294+.53*snug+.013*twist),-.446+.149*snug+.018*breath,1.055-.065*snug]
     const paw=lerp(grip,[s*(1.106+.085*sin(t*8)),.35+.053*breath,.702],hi)
     const elbow=[s*(.76+.182*snug+.09*hi),-.48+.215*hi,.43],axis=unit(sub(elbow,paw)),across=unit(cross(axis,[0,1,0]))
     const cut=add(paw,mul(axis,.204)),len=hypot(...sub(elbow,cut))
     const wrist=new Frame(chest.rot(across),chest.rot(axis),chest.rot(cross(across,axis)),chest.at(cut))
     draw(sleeve,chest.move(s*.657,-.371,.261).scale(.303,.301,.307),red)
     draw(sleeve,wrist.move(0,len*.55,0).scale(.301,.251+.51*len,.308),red)
     draw(cuff,wrist.scale(.235,.093,.236),[.77,.168,.051])
     draw(ring,wrist.move(0,-.088,0).rx(PI*.5).scale(.202,.202,.088),red)
     const bend=lerp(add(grip,[0,0,.032]),[start[0]+s*.065,-.411,1.025],hi)
     const end=add(bend,[s*(.022-.062*snug)+.033*sin(t*1.17+s*.7)+.124*hi,-.415+.108*snug+.012*twist,.133])
     rope(chest,start,add(start,[s*.03,-.088,.112]),add(bend,[-s*.082,.11,0]),bend)
     rope(chest,bend,add(bend,[s*.042,-.112,.013]),add(end,[-.026*twist,.13,.019]),end)
     const hand=chest.move(...paw).rz(s*(.24+.52*hi))
     draw(mitten,hand.move(s*.053,.005,-.051).scale(.171,.175,.161),fur,2)
     draw(mitten,hand.move(-s*.064,.041,.088).rz(s*.54).scale(.077,.09,.074),fur,2)
     for(let k=0;k<3;k++){
       const y=.066-.061*k
       draw(mitten,hand.move(s*(.039+Math.abs(y)*.20),y-.023,.108).rz(s*.065).scale(.085,.052,.054),fur,2)
     }
     const knot=chest.move(...end).rz(.086*twist+s*.097)
     draw(plain,knot.move(0,-.014,0).scale(.057,.055,.057),cream,0)
     for(const a of [-.32,.32])draw(ring,knot.rz(a).rx(PI*.5).scale(.054,.054,.085),cream,0)
     draw(tassel,knot.move(0,-.105,0).scale(.061,.063,.064),cream,0)
   }
 }
}

async function start(){
 const gl=canvas.getContext('webgl2',{alpha:true,antialias:true,powerPreference:'low-power'})
 if(!gl||!window.DecompressionStream)return
 const draw=await stage(gl)
 const reduce=matchMedia('(prefers-reduced-motion: reduce)'), pause=document.querySelector('#pause')
 let active=true,paused=reduce.matches,raf=0,prev=0,t=0,nextLook=1+random(),blinkAt=1.3+random()*.7
 let slow=0,cap=815
 let x=0,y=0,ex=0,ey=0,yaw=0,tilt=0,focus=0,point=null,drag=0,last=-6,trick=0,deadline=0
 const schedule=()=>{if(!raf&&active&&!document.hidden)raf=requestAnimationFrame(frame)}
 function resize(){
   const w=Math.min(cap,Math.round(pet.clientWidth*min(devicePixelRatio,2)))
   if(w>0 && canvas.width!==w){canvas.width=w;canvas.height=Math.round(w*1.12)}
   schedule()
 }
 function frame(now){
   raf=0
   if(!active||document.hidden)return
   if(prev&&!paused&&now-prev<13){schedule();return}
   const dt=prev?min(.105,(now-prev)/1000):.016
   prev=now
   if(!paused && cap>460){
     slow=dt>.038?slow+1:max(0,slow-1)
     if(slow>=21){slow=0;cap=max(460,Math.round(cap*.8));resize()}
   }
   if(!paused||t<deadline)t+=dt
   const ease=k=>paused&&t>=deadline?0:1-exp(-k*dt)
   if(t>nextLook&&t>focus&&!point){x=(random()-.5)*1.24;y=(random()-.43)*.84;nextLook=t+2.7+random()*5}
   if(t>blinkAt+.34)blinkAt=t+3.8+random()*3.7
   const blink=min(1,1.52*sin(PI*max(0,min(1,(t-blinkAt)/.33))))
   ex+=(x-ex)*ease(6.7);ey+=(y-ey)*ease(6.7)
   yaw+=((ex*.25+.113*sin(t*.974))-yaw)*ease(point?10:3.3)
   tilt+=(ex*.078+.058*sin(t*1.42)-tilt)*ease(2.4)
   const life=t-last,smooth=q=>q*q*(3-2*q)
   const gesture=smooth(max(0,min(1,life/.58,(2.25-life)/.83)))
   draw(t,yaw,tilt,ex,ey,blink,trick===0?gesture:0,trick===1?.79*gesture:0,trick===0?gesture*.64:0)
   const pose=life>=2.25?'idle':gesture>.84?(trick===0?'wave':'hood'):'moving'
   if(canvas.dataset.pose!==pose)canvas.dataset.pose=pose
   if(!canvas.classList.contains('ready')){canvas.classList.add('ready');pet.disabled=false;pause.hidden=false}
   if(!paused||t<deadline)schedule()
   else prev=0
 }
 const pauseSync=()=>{pause.textContent=paused?'Включить движение':'На паузу';pause.setAttribute('aria-pressed',String(paused));document.body.classList.toggle('still',paused);schedule()}
 pause.onclick=()=>{paused=!paused;deadline=0;pauseSync()}
 reduce.onchange=()=>{paused=reduce.matches;pauseSync()}
 function look(e){
   if(paused)return
   const a=pet.getBoundingClientRect()
   x=clamp((e.clientX-a.left-a.width*.5)/(a.width*.59))
   y=clamp((a.top+a.height*.36-e.clientY)/(a.height*.6))
   focus=t+1.4;nextLook=focus+.55
 }
 pet.onpointerdown=e=>look(e)
 window.addEventListener('woomi-success',()=>{last=t;trick=0;deadline=t+2.4;schedule()})
 pet.onclick=e=>{
   if(t-last<2.2&&t<deadline)return
   trick=last<0?0:1-trick;last=t;deadline=t+2.4;nextLook=deadline;schedule()
 }
 document.addEventListener('visibilitychange',()=>{prev=0;schedule()})
 new IntersectionObserver(([entry])=>{active=entry.isIntersecting;prev=0;schedule()}).observe(pet)
 new ResizeObserver(resize).observe(pet)
 canvas.addEventListener('webglcontextlost',()=>{active=false;canvas.classList.remove('ready');pause.hidden=true;pet.disabled=true})
 pauseSync();resize()
}
start().catch(e=>console.warn('WOOMI 3D',e.message))

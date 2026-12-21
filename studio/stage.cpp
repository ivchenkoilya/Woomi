// Parametric plush. Right-handed, Y up. Vertex attribute 3 is the hood drawcord morph.
#include <GLES3/gl3.h>
#include <algorithm>
#include <cmath>
#include <vector>
#include <cstdio>
#include <cstdint>
#ifdef __ANDROID__
#include <jni.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#define NOTE(s) __android_log_print(ANDROID_LOG_ERROR,"WoomiGL","%s",s)
#else
#define NOTE(s) fprintf(stderr,"%s\n",s)
#endif
namespace {
using namespace std;
constexpr float pi=3.14159265f, tau=2*pi;
float sq(float a){return a*a;}
float sat(float a){return clamp(a,0.f,1.f);}
struct V{
 float x=0,y=0,z=0;
 V operator+(V a)const{return{x+a.x,y+a.y,z+a.z};}
 V operator-(V a)const{return{x-a.x,y-a.y,z-a.z};}
 V operator*(float s)const{return{x*s,y*s,z*s};}
 float len()const{return sqrt(x*x+y*y+z*z);}
 V unit()const{return *this*(1.f/max(.000001f,len()));}
 V cross(V a)const{return{y*a.z-z*a.y,z*a.x-x*a.z,x*a.y-y*a.x};}
};
V mix(V a,V b,float t){return a*(1-t)+b*t;}
struct Frame{
 V x{1,0,0},y{0,1,0},z{0,0,1},p{};
 V rot(V a)const{return x*a.x+y*a.y+z*a.z;}
 V at(V a)const{return p+rot(a);}
 Frame shift(V d) const{return{x,y,z,at(d)};}
 Frame scale(float a,float b,float c)const{return{x*a,y*b,z*c,p};}
 Frame rz(float a)const{return{x*cos(a)+y*sin(a),y*cos(a)-x*sin(a),z,p};}
 Frame ry(float a)const{return{x*cos(a)-z*sin(a),y,x*sin(a)+z*cos(a),p};}
 Frame rx(float a)const{return{x,y*cos(a)+z*sin(a),z*cos(a)-y*sin(a),p};}
 Frame tube(V a,V b,float r)const{
  V k=(b-a).unit(),i=k.cross(abs(k.x)<.8?V{1,0,0}:V{0,1,0}).unit();
  return {rot(i*r),rot(k.cross(i)*r),rot((b-a)*.5f),at((a+b)*.5f)};
 }
};
const char* vert=R"GL(#version 300 es
layout(location=0) in vec3 p;
layout(location=1) in vec3 n;
layout(location=2) in float value;
layout(location=3) in vec3 delta;
uniform mat4 tr;
uniform vec2 view;
uniform float morph;
uniform vec3 path[4];
uniform vec4 dye;
out vec3 normal;
out vec3 world;
out vec3 local;
out float tone;
void main(){
 vec3 pos=p+morph*delta;
 vec3 norm=n;
 if(dye.a==6.){
   // One continuous braided tube per Bezier span. Binormal from chest front.
   float u=p.z, v=1.-u;
   vec3 a=mix(path[0],path[1],u), b=mix(path[1],path[2],u), c=mix(path[2],path[3],u);
   vec3 d=mix(a,b,u), e=mix(b,c,u);
   vec3 axis=normalize(e-d);
   vec3 i=normalize(cross(axis,vec3(0.,0.,1.)));
   vec3 j=cross(axis,i);
   norm=normalize(i*p.x+j*p.y);
   pos=mix(d,e,u)+.032*(i*p.x+j*p.y);
 }
 world=(tr*vec4(pos,1.)).xyz;
 mat3 b=mat3(tr);
 normal=normalize(b*(norm/vec3(dot(b[0],b[0]),dot(b[1],b[1]),dot(b[2],b[2]))));
 tone=value;
 local=p;
 gl_Position=vec4(world.x*view.x,(world.y-.02)*view.y,-world.z*.18,1.-world.z*.052);
})GL";
const char* frag=R"GL(#version 300 es
precision highp float;
in vec3 normal;
in vec3 world;
in vec3 local;
in float tone;
uniform sampler2D fibres;
uniform vec4 lid,span;
uniform float shut;
uniform vec4 dye;
uniform float mood;
out vec4 outColor;
float hash(vec3 p){
 p=fract(p*vec3(.1031,.1030,.0973));
 p+=dot(p,p.yxz+33.33);
 return fract((p.x+p.y)*p.z);
}
void main(){
 if(shut>0.){
   float v=dot(lid,vec4(world,1.));
   float u=dot(span,vec4(world,1.));
   float aperture=(1.-shut)*.288;
   if(abs(v+shut*(.026-1.24*u*u))>aperture)discard;
 }
 vec3 N=normalize(normal);
 vec3 L=normalize(vec3(-.55,.9,.68));
 vec3 eye=normalize(vec3(-world.xy*.06,1.));
 float edge=pow(1.-clamp(dot(N,eye),0.,1.),2.4);
 float shine=max(0.,dot(N,normalize(eye+L)));
 float glow=max(0.,dot(N,normalize(vec3(.78,.45,-.58))));
 float lit=max(0.,(dot(N,L)+.37)/1.37);
 float occ=mix(.65,1.,smoothstep(-1.48,-1.13,world.y));
 vec3 light=mix(vec3(1.,.79,.81),vec3(1.,1.,.99),lit)*(.58+.48*lit+.08*N.y);
 vec3 c=dye.rgb*light;
 if (dye.a==1. || dye.a==2.){
    // Weave and velvet are anchored in model space. Mipmaps filter the twist at oblique angles.
    bool fleece=dye.a==1.;
    vec2 uv=local.xy+local.z*vec2(.19,.225);
    vec2 uv2=local.zy+local.x*vec2(.23,.094);
    float fiber=texture(fibres,uv*(fleece?.56:.42)).r;
    float side=texture(fibres,uv2*(fleece?.67:.59)).r;
    float height=mix(fiber,side,smoothstep(.54,.96,abs(N.x)));
    // Velvet absorbs diffuse light. Only the hoodie carries the fabric relief.
    float napNoise=texture(fibres,uv*.279).r;
    height=.5+(height-.5)*(fleece?.87:.44);
    float ridges=(height-.5)*.82;
    vec3 nap=normalize(N-vec3(dFdx(height),dFdy(height),0.)*.58);
    float scatter=pow(max(0.,1.-abs(dot(nap,eye))),2.);
    float sheen=pow(max(0.,dot(nap,normalize(vec3(-.19,.9,.64)))),4.);
    float bounce=.5+.5*dot(nap,L);
    c*=.84+.19*bounce+.88*ridges;
    c+=dye.rgb*.074*sheen;
    c+=mix(vec3(.35,.145,.057),vec3(.58,.42,.93),smoothstep(-.66,.94,N.x))*scatter*(.26+.42*lit);
    c+=vec3(.065,.05,.04)*smoothstep(.32,.9,lit)*(.21+height*.56);
    if(!fleece){
       c*=.65;
       c+=vec3(.054,.039,.048)*smoothstep(.49,.72,height)*(.34+lit);
    }else{
       c=mix(c,vec3(1.,.56,.24),.21*sheen);
       c+=vec3(.015,.03,.08)*max(0.,N.x);
       c*=mix(vec3(.84,.52,.38),vec3(1.),smoothstep(.20,.77,lit));
    }
    c+=vec3(1.,.79,.59)*((napNoise-.49)*.17+(height-.5)*.18);
 }
 if(dye.a==7.){
    float r=length(local.xy);
    c=mix(vec3(.12,.078,.21),vec3(.29,.16,.35),smoothstep(.2,1.,r));
    float star=abs(local.x)*abs(local.y);
    float glint=(1.-smoothstep(.036,.054,star))*(1.-smoothstep(.54,.77,r));
    c=mix(c,mix(vec3(1.,.72,.31),vec3(.84,.9,1.),mood),glint);
    c+=vec3(.67,.4,.19)*exp(-r*4.);
 }
 if(dye.a==3.){
    float d=length(local.xy);
    float rays=sin(atan(local.y,local.x)*51.+6.*d);
    c=mix(dye.rgb,vec3(.49,.211,.093)*(.92+.18*rays),smoothstep(.56,.73,d)*(1.-smoothstep(.81,.98,d)));
    c+=vec3(.193,.135,.24)*smoothstep(.04,.68,local.y)+.115*pow(shine,19.)+.12*edge;
 }
 if(dye.a==5.) c=dye.rgb*(.54+.52*lit)+vec3(1.,.86,.64)*(.83*pow(shine,20.)+.36*edge);
 if(dye.a==6.) c+=.16*pow(shine,6.);
 if(dye.a==4.) c=dye.rgb;
 if(dye.a<3.){
   c+=mix(vec3(.51,.28,.21),vec3(.27,.87,.70),mood)*pow(glow,2.);
   c+=vec3(.10,.027,.016)*max(0.,-N.y);
   float back=max(dot(N,normalize(vec3(-.74,.67,-.47))),0.);
   c+=mix(vec3(.28,.145,.47),vec3(.20,.91,.78),mood)*back*back*(.48+.48*edge);
   c+=vec3(.17,.088,.24)*edge*smoothstep(.05,.88,world.y);
   c*=mix(vec3(.91,.91,.955),vec3(1.),lit);
 }
 outColor=vec4(c*tone*occ,1.);
})GL";
const char* flat=R"GL(#version 300 es
out vec2 uv;
void main(){uv=vec2((gl_VertexID<<1)&2,gl_VertexID&2);gl_Position=vec4(uv*2.-1.,.999,1.);})GL";
const char* sky=R"GL(#version 300 es
precision highp float;
in vec2 uv;
uniform vec2 view;
uniform vec3 base;
uniform float mood, jump, clockTime, fx, parallax;
uniform vec3 emotion;
out vec4 outColor;
float hash(vec2 a){
    vec3 z=fract(a.xyx*vec3(.1031,.11369,.13787));
    z+=dot(z,z.yzx+19.19);
    return fract((z.x+z.y)*z.z);
}
float ridge(float x){
    float i=floor(x),f=fract(x);
    return mix(hash(vec2(i,11.)),hash(vec2(i+1.,11.)),smoothstep(0.,1.,f));
}
float stars(vec2 p,float z,float t) {
    vec2 a=p*z+vec2(.17*t,-.09*t);
    vec2 cell=floor(a);
    float h=hash(cell);
    vec2 r=fract(a)-.17-.66*vec2(h,hash(cell+.21));
    float d=length(r);
    float life=.55+.45*cos(21.*h+t*(1.1+1.5*h));
    float radius=(.011+.019*h)*(.64+.55*life);
    float light=1.-smoothstep(radius*.28,radius+.006,d);
    light+=.53*exp(-d*24.);
    if(h>.84)light+=max(0.,1.-abs(r.x*r.y)*430.-d*6.);
    return light*life;
}
vec3 comet(vec2 p,float time,float period,float salt){
    float cycle=floor(time/period);
    float seed=hash(vec2(cycle,salt));
    float u=fract(time/period)*period;
    if(u>2.65)return vec3(0.);
    float speed=2.18+seed*.40;
    float slope=.24+.27*seed;
    vec2 origin=vec2(2.16,1.18+.60*hash(vec2(salt,cycle)));
    vec2 r=p-origin+vec2(1.,slope)*speed*u;
    vec2 d=normalize(vec2(1.,slope));
    float x=dot(r,d),y=dot(r,vec2(-d.y,d.x));
    float line=smoothstep(-.01,.008,x)*exp(-abs(y)*145.-max(x,0.)*3.5);
    float core=exp(-length(r)*64.);
    return (vec3(1.,.82,.66)*core*1.72+vec3(.91,.63,.93)*line*.93)*(1.-smoothstep(1.91,2.60,u));
}
// Drifting sparks with independent lifetimes, depth and colour.
vec3 sparks(vec2 p,float t,float z){
    vec2 q=p*z-vec2(.26*sin(t*.83+p.y*1.67),t*(.64+.09*z));
    vec2 id=floor(q);
    float h=hash(id);
    vec2 uv=fract(q)-.5-.27*sin(vec2(7.,18.)*h+t*vec2(.64,.49));
    float d=length(uv);
    float life=smoothstep(.28,.96,.5+.5*sin(39.*h+1.73*t));
    vec3 tint=mix(vec3(1.,.52,.18),vec3(.29,1.,.93),smoothstep(.3,.69,h));
    return tint*life*(exp(-d*14.)*.36+1.-smoothstep(.005,.017+.026*h,d));
}
vec3 saturn(vec3 c,vec2 p,float t) {
    vec2 r=mat2(.925,.38,-.38,.925)*p;
    float band=length(r*vec2(1.,4.6));
    float ring=(1.-smoothstep(.012,.021,abs(band-.229)))*(.78+.18*cos(378.*band));
    ring+=.39*(1.-smoothstep(.002,.006,abs(band-.259)));
    c+=vec3(.34,.115,.048)*exp(-5.8*length(p));
    float l=length(p);
    vec3 n=vec3(p/.139,sqrt(max(0.,1.-dot(p,p)/(.139*.139))));
    float sun=clamp(dot(n,normalize(vec3(-.52,.79,.57))),0.,1.);
    vec3 body=mix(vec3(.45,.105,.098),vec3(1.,.55,.16),sun)+vec3(.21,.15,.06)*sun*sun;
    float cloud=r.y+.009*sin(16.*r.x+.3*t)+.016*n.z;
    body+=.023*sin(93.*cloud)+.018*sin(293.*cloud+1.3*n.z);
    body*=.69+.31*smoothstep(-.04,.22,sun);
    body+=vec3(.65,.26,.1)*pow(1.-n.z,3.)*(.26+.74*sun);
    c=mix(c,body,1.-smoothstep(.134,.14,l));
    if(r.y<0.||l>.138)c+=vec3(.43,.23,.105)*exp(-abs(band-.227)*38.);
    return mix(c,vec3(1.,.807,.51),.96*ring*max(step(r.y,0.),step(.138,l)));
}
void main(){
    float t=clockTime;
    vec2 p=(uv*2.-1.)/view;
    float pan=.14*parallax;
    p.x+=pan;
    float edge=smoothstep(0.,.12,min(uv.y,1.-uv.y));
    float horizon=exp(-abs(p.y+.75)*2.06);
    vec3 violet=mix(vec3(.18,.088,.36),vec3(.08,.24,.35),mood);
    vec3 c=vec3(.045,.034,.11)+violet*(horizon+.48*exp(-dot(p,p)*.52));
    c+=vec3(.56,.32,.76)*horizon*horizon;
    c+=vec3(.31,.04,.09)*emotion.y*horizon;
    if(p.y>-.95){
        // Interference of two independently moving curtains. No source plate.
        float a=t*.37;
        float x=p.x+.25*sin(a*.67+p.y);
        float f=p.y-.45-.37*sin(1.93*x+a)-.18*cos(x*3.6-1.53*a);
        float g=p.y-.48+.42*cos(1.95*x-a*.78)+.25*sin(4.6*x+a*.44);
        float threads=.84+.12*sin(x*41.+sin(x*7.+a)*3.+a)+.04*sin(x*82.+a);
        float pink=exp(-abs(f)*3.35)+.37*exp(-abs(f)*15.);
        float curtain=exp(-abs(g)*3.86)*(.52+.48*smoothstep(-.1,.1,g))+.19*exp(-abs(g)*19.);
        c+=mix(vec3(.21,.082,.38),vec3(.53,.13,.66),mood)*pink*(.23+.13*cos(a+p.y)+.24*emotion.x+.49*mood);
        if(mood>.004){
            float k=x+.09*sin(4.*x+.84*t)+.05*cos(6.*x-.95*t);
            float ribbon=p.y-.98-.33*cos(3.*k+.82*t)-.055*sin(k*9.-a);
            float veil=exp(-abs(ribbon)*mix(9.,2.85,smoothstep(-.08,.11,ribbon)));
            float shafts=.46+.38*ridge(k*23.+t)+.16*ridge(k*65.+t*.6);
            c+=mix(vec3(.1,.37,.96),vec3(.1,.98,.76),.5+.5*sin(x*3.41-t*.64))*veil*shafts*mood*.8;
            c+=vec3(.19,.06,.29)*mood*ridge(2.4*x+p.y+t*.18)*exp(-abs(p.y-1.16)*1.75);
        }
        c+=mix(vec3(.22,.149,.56),vec3(.058,.94,.66),mood)*curtain*threads*(.14+.90*mood);
        c+=vec3(.78,.67,1.)*stars(p,4.65,t*.87)*(.68+.36*mood);
        if(fx>1.5)c+=vec3(.64,.72,1.)*stars(p+vec2(.37+pan,.51),7.46,t*1.34)*(.28+.49*mood);
        if(fx>2.5)c+=vec3(.99,.74,.59)*stars(p,9.9,t*.48)*(.20+.42*mood);
        if(fx>.5 && mood>.005){
            c+=mood*comet(p,t+5.31,6.45,1.2);
            c+=mood*sparks(p,t,2.6)*(.69+.49*emotion.z);
            if(fx>1.5){
                c+=mood*comet(vec2(-p.x,p.y+.25),t+4.19,9.75,3.6)*vec3(.69,.89,1.);
                c+=mood*sparks(p+vec2(.34,-.11),t*.63,4.9)*.47;
            }
        }
        vec2 planet=p-vec2(1.36+.068*sin(.49*t),1.28+.076*cos(.61*t));
        if(abs(planet.x)<.72&&abs(planet.y)<.68)c=saturn(c,planet,t);
        vec2 moon=p-vec2(-1.32+.075*cos(t*.51),-.21+.072*sin(t*.74));
        float r=length(moon);
        c+=vec3(.18,.057,.32)*exp(-r*10.);
        c=mix(c,vec3(.53,.28,.92)+vec3(.35,.39,.23)*clamp(.32+6.*(moon.y-moon.x),0.,1.),1.-smoothstep(.079,.085,r));
    }
    float field=length((p-vec2(.0,.02))*vec2(1.,.9));
    float energy=clamp(mood+emotion.x*(.51+.34*sin(t*2.5)),0.,1.);
    vec3 rim=mix(vec3(.53,.29,1.),vec3(.18,1.,.82),mood);
    float orbit=field-1.44-.043*sin(2.2*t+3.*p.x);
    float flare=.5+.5*sin(p.y*3.+p.x*1.1+t*2.1);
    c+=rim*energy*(.17*exp(-abs(orbit)*6.)+.19*flare*exp(-abs(orbit)*100.));
    c+=rim*emotion.z*.21*exp(-abs(field-1.52)*3.8);
    if(p.y<-.30){
        // Three overlapping ridges with different parallax and distant lights.
        for(int k=0;k<3;k++){
            float i=float(k);
            float x=p.x+pan*i+.029*sin(.18*t+i)+i*37.;
            float h=-.99-.131*i+.16*abs(p.x)+.17*(ridge(x*2.)-.5)+.066*ridge(x*5.)+.029*ridge(x*14.);
            vec3 land=mix(vec3(.092,.051,.193),vec3(.248,.132,.382),clamp(.51-p.y+h-i*.22,0.,1.));
            land+=vec3(.24,.095,.27)*exp(-abs(p.y-h+.137)*11.);
            land+=mix(vec3(.18,.076,.2),vec3(.068,.34,.34),mood)*exp(-abs(p.y-h)*23.);
            land+=vec3(.12,.06,.15)*(ridge(x*22.+p.y*4.)-.5)*smoothstep(.0,.25,h-p.y);
            c=mix(c,land,1.-smoothstep(h-.008,h+.008,p.y));
            if(k==1){
                float light=hash(vec2(floor(p.x*29.),0.));
                light*=1.-.23*abs(fract(p.x*29.)-.5);
                c+=vec3(1.,.45,.12)*smoothstep(.77,.95,light)*exp(-abs(p.y-h-.012)*119.)*(.72+.28*cos(t+light*10.));
            }
        }
        float surf=-1.20-.12*p.x*p.x+.016*cos(p.x*8.);
        float depth=max(surf-p.y,0.);
        vec3 ground=vec3(.064,.035,.115)+vec3(.316,.109,.137)*exp(-depth*7.);
        ground+=vec3(1.,.52,.18)*exp(-abs(p.y-surf)*49.);
        ground+=vec3(.074,.048,.077)*ridge(p.x*13.+p.y*41.);
        ground+=vec3(.06,.25,.245)*mood*exp(-depth*11.);
        float shade=exp(-p.x*p.x*1.86-48.*(p.y+1.526)*(p.y+1.526));
        ground*=1.-.93*shade*(1.-jump*.42);
        c=mix(c,ground,1.-smoothstep(surf-.007,surf+.007,p.y));
    }
    outColor=vec4(mix(base,c,edge),1.);
})GL";
GLuint compile(GLenum type,const char* s){
 GLuint id=glCreateShader(type);
 glShaderSource(id,1,&s,nullptr);glCompileShader(id);
 GLint ok=0;glGetShaderiv(id,GL_COMPILE_STATUS,&ok);
 if(!ok){char msg[2048];glGetShaderInfoLog(id,2048,nullptr,msg);NOTE(msg);}
 return id;
}
GLuint program(const char* v,const char* f){
 auto a=compile(GL_VERTEX_SHADER,v),b=compile(GL_FRAGMENT_SHADER,f);
 GLuint id=glCreateProgram();glAttachShader(id,a);glAttachShader(id,b);
 glLinkProgram(id);glDeleteShader(a);glDeleteShader(b);
 GLint ok;glGetProgramiv(id,GL_LINK_STATUS,&ok);
 if(!ok){char msg[2048];glGetProgramInfoLog(id,2048,nullptr,msg);NOTE(msg);}
 return id;
}
struct Vertex{V p,n;float tone;V delta;};
struct Mesh{
 GLuint vao=0;int count=0,skin=0;
 unsigned seed=921853;
 float randf(){seed^=seed<<13;seed^=seed>>17;seed^=seed<<5;return (seed%100000)*.00001f;}
 template<class F> void surface(int m,int n,F f,int tufts=0,float len=0,bool reverse=false){
  vector<Vertex> vv;vector<unsigned> idx;
  vv.reserve((m+1)*(n+1)+tufts*3);idx.reserve(m*n*6+tufts*3);
  for(int j=0;j<=n;j++)for(int i=0;i<=m;i++){
   float u=tau*i/m,v=float(j)/n;
   Vertex a=f(u,v);
   V du=f(u+.001f,v).p-f(u-.001f,v).p;
   V dv=f(u,min(.99999f,v+.001f)).p-f(u,max(.00001f,v-.001f)).p;
   V normal=du.cross(dv).unit()*(reverse?-1.f:1.f);
   if(normal.len()<.1)normal={0,v>.5?1.f:-1.f,0};
   a.n=normal;
   vv.push_back(a);
   if(i<m&&j<n){
    unsigned k=i+j*(m+1),b=k+m+1;
    idx.insert(idx.end(),{k,k+1,b,b,k+1,b+1});
   }
  }
  skin=(int)idx.size();
  for(int i=0;i<tufts;i++){
   unsigned q=3*unsigned(randf()*(2*m*n));
   auto a=vv[idx[q]],b=vv[idx[q+1]],c=vv[idx[q+2]];
   float s=randf(),t=randf();if(s+t>1){s=1-s;t=1-t;}
   V p=a.p+(b.p-a.p)*s+(c.p-a.p)*t;
   V nrm=(a.n+(b.n-a.n)*s+(c.n-a.n)*t).unit();
   V drift={randf()-.5f,randf()-.77f,randf()-.5f};
   V w=nrm.cross(drift).unit()*(len*(.023f+.039f*randf()));
   V tip=p+(nrm*.78f+drift)*((.36f+.68f*randf())*len);
   auto k=(unsigned)vv.size();
   float tone=a.tone*(.86f+.20f*randf());
   V delta=a.delta+(b.delta-a.delta)*s+(c.delta-a.delta)*t;
   vv.push_back({p-w,nrm,tone,delta});vv.push_back({p+w,nrm,tone,delta});
   vv.push_back({tip,(nrm+drift*.36f).unit(),tone*1.08f,delta});
   idx.insert(idx.end(),{k,k+1,k+2});
  }
  // Static triangle streams avoid index-buffer shadow copies in emulated GLES.
  vector<Vertex> stream;
  stream.reserve(idx.size());
  for(unsigned i:idx) stream.push_back(vv[i]);
  count=(int)stream.size();GLuint vbo;
  glGenVertexArrays(1,&vao);glBindVertexArray(vao);
  glGenBuffers(1,&vbo);glBindBuffer(GL_ARRAY_BUFFER,vbo);
  glBufferData(GL_ARRAY_BUFFER,stream.size()*sizeof(Vertex),stream.data(),GL_STATIC_DRAW);
  for(unsigned i=0;i<4;i++){
   glVertexAttribPointer(i,i==2?1:3,GL_FLOAT,GL_FALSE,sizeof(Vertex),(void*)(uintptr_t)((i==3?7:i*3)*4));
   glEnableVertexAttribArray(i);
  }
  glBindVertexArray(0);
  // Keep buffers resident until the private EGL context is destroyed.
  // Early deletion confuses the emulator GLES command encoder.
 }
};
Vertex ball(float u,float v){
 float b=(v-.5f)*pi;
 return {{sin(u)*cos(b),sin(b),cos(u)*cos(b)},{},1,{}};
}
template<size_t N> V curve(const V (&keys)[N],float v){
 float t=sat(v)*(N-1);
 int k=min((int)N-2,(int)t);t-=k;
 V a=keys[max(k-1,0)],b=keys[k],c=keys[k+1],d=keys[min(k+2,(int)N-1)];
 return b+((c-a)+((a*2-b*5+c*4-d)+(b*3-a-c*3+d)*t)*t)*(.5f*t);
}
void yarnMap(){
 // A single-channel, non-periodic nap for low-memory and battery saver modes.
 constexpr int N=512;
 vector<unsigned char> map(N*N);
 unsigned seed=4444;
 auto noise=[&](){seed=1664525u*seed+1013904223u;return (seed>>8)/16777216.f-.5f;};
 for(int y=0;y<N;y++)for(int x=0;x<N;x++){
    float u=tau*x/N,v=tau*y/N;
    float wool=6*sin(4*u+11*v+sin(17*u+v))+4*cos(16*u-13*v+cos(11*u));
    map[y*N+x]=(unsigned char)(124+wool+93*noise());
 }
 for(int i=0;i<43000;i++){
    int x=(int)((noise()+.5f)*N),y=(int)((noise()+.5f)*N);
    float tilt=noise(),tone=66*noise();
    for(int j=1;j<6;j++){
       auto &v=map[((y+j)&511)*N+((x+int(j*tilt))&511)];
       v=(unsigned char)clamp(v+tone*sin(pi*j/6),0.f,255.f);
    }
 }
 GLuint texture;
 glGenTextures(1,&texture);glBindTexture(GL_TEXTURE_2D,texture);
 glTexImage2D(GL_TEXTURE_2D,0,GL_R8,N,N,0,GL_RED,GL_UNSIGNED_BYTE,map.data());
 glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
 glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR_MIPMAP_LINEAR);
 glGenerateMipmap(GL_TEXTURE_2D);
}
const V red{1,.345f,.076f},darkred{.94f,.26f,.042f},fur{.107f,.080f,.105f},cream{1,.906f,.757f};
#include "plush.inc"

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
uniform vec4 dye;
uniform float mood;
out vec4 outColor;
float hash(vec3 p){
 p=fract(p*vec3(.1031,.1030,.0973));
 p+=dot(p,p.yxz+33.33);
 return fract((p.x+p.y)*p.z);
}
void main(){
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
    height=.5+(height-.5)*(fleece?.58:.17);
    float ridges=(height-.5)*.82;
    vec3 nap=normalize(N-vec3(dFdx(height),dFdy(height),0.)*.58);
    float scatter=pow(max(0.,1.-abs(dot(nap,eye))),2.);
    float sheen=pow(max(0.,dot(nap,normalize(vec3(-.19,.9,.64)))),4.);
    float bounce=.5+.5*dot(nap,L);
    c*=.86+.19*bounce+.75*ridges;
    c+=dye.rgb*.12*sheen;
    c+=mix(vec3(.35,.145,.057),vec3(.58,.42,.93),smoothstep(-.66,.94,N.x))*scatter*(.36+.65*lit);
    c+=vec3(.13,.11,.12)*smoothstep(.32,.9,lit)*(.21+height*.56);
    if(!fleece){
       c*=.56;
       c+=vec3(.054,.039,.048)*smoothstep(.49,.72,height)*(.34+lit);
    }else{
       c=mix(c,vec3(1.,.56,.24),.21*sheen);
       c+=vec3(.015,.03,.08)*max(0.,N.x);
    }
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
    float rays=sin(atan(local.y,local.x)*34.+4.*d);
    c=mix(dye.rgb,vec3(.38,.183,.081)*(.92+.18*rays),smoothstep(.54,.8,d)*(1.-smoothstep(.81,.98,d)));
    c+=vec3(.193,.135,.24)*smoothstep(.04,.68,local.y)+.29*pow(shine,19.)+.12*edge;
 }
 if(dye.a==5.) c=dye.rgb*(.54+.52*lit)+vec3(1.,.86,.64)*(.83*pow(shine,20.)+.36*edge);
 if(dye.a==6.) c+=.16*pow(shine,6.);
 if(dye.a==4.) c=dye.rgb;
 if(dye.a<3.){
   c+=mix(vec3(.51,.28,.21),vec3(.41,.37,.77),mood)*pow(glow,2.);
   c+=vec3(.10,.027,.016)*max(0.,-N.y);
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
uniform float mood;
uniform float jump;
uniform float clockTime;
uniform vec3 emotion;
uniform float fx;
float noise21(vec2 a){vec3 z=fract(a.xyx*vec3(.1031,.11369,.13787));z+=dot(z,z.yzx+19.19);return fract((z.x+z.y)*z.z);}
vec3 flecks(vec2 p,float scale,float t,vec3 c,float dark){
 vec2 a=p*scale+vec2(.13*t,-t);
 vec2 id=floor(a);
 float h=noise21(id);
 vec2 r=fract(a)-.18-.64*vec2(h,noise21(id+7.13));
 float d=length(r);
 float w=.021+.036*h;
 float l=.56+.44*cos(20.*h+t*8.);
 float k=(1.-smoothstep(w*.47,w,d)) + exp(-d*19.)*.48;
 if(h>.77) k+=max(0.,1.-abs(r.x*r.y)*630.-d*5.);
 return c*k*l*mix(.68,.95,dark)*smoothstep(.73,1.26,length(p));
}
vec3 moon(vec3 c,vec2 p,vec3 col,float r){
 vec2 q=p/r;
 float d=length(q);
 float z=sqrt(max(0.,1.-dot(q,q)));
 float tone=clamp(dot(vec3(q,z),normalize(vec3(-.6,.8,.54))),0.,1.);
 vec3 body=col*(.76+tone*.29)+vec3(.2,.14,.08)*tone*tone;
 vec2 ring=mat2(.91,.42,-.42,.91)*q;
 float k=abs(length(ring*vec2(1.,4.))-1.6);
 c=mix(c,body,1.-smoothstep(.96,1.025,d));
 return mix(c,vec3(1.,.844,.63),.88*(1.-smoothstep(.04,.18,k))*max(step(ring.y,0.),step(1.,d)));
}
out vec4 outColor;
void main(){
 vec2 p=(uv*2.-1.)/view;
 float dark=step(base.r,.4);
 float d=length(p-vec2(.0,.08));
 float mask=smoothstep(.0,.17,min(uv.y,1.-uv.y));
 vec3 halo=mix(vec3(1.,.68,.54),vec3(.28,.155,.49),dark);
 halo=mix(halo,mix(vec3(.58,.65,1.),vec3(.082,.46,.446),dark),mood);
 halo=mix(halo,vec3(.43,.108,.194),emotion.y*.72);
 vec3 c=mix(base,halo,exp(-.51*d*d)*1.23);
 vec3 stroke=mix(vec3(1.,.99,.9),vec3(1.,.71,.56),dark);
 stroke=mix(stroke,vec3(.34,1.,.84),mood);
 float energy=clamp(mood+emotion.x*(.69+.17*cos(clockTime*5.)),0.,1.);
 float r=length((p-vec2(0.,.16))*vec2(1.,.93));
 if(fx>.5){
    vec2 n=p*.91;
    float t=clockTime*.34;
    n+=vec2(.21*sin(t+n.y*2.),.24*cos(n.x*1.6-t));
    float nebula=sin(n.x*2.3+n.y*1.88+t)+.42*cos(n.y*4.2-t*2.9+n.x*3.76)+.13*sin(n.x*9.1+n.y*7.1+2.*t);
    float dust=exp(-abs(nebula)*2.75);
    c+=mix(vec3(.27,.15,.54),vec3(.069,.48,.48),mood)*dust*.35;
    float phase=mod(clockTime+2.,6.8);
    vec2 track=p-vec2(1.89-2.66*phase,1.75-.86*phase);
    track=mat2(.951,-.307,.307,.951)*track;
    c+=vec3(1.,.78,.59)*(.92*exp(-length(track)*58.)+step(0.,track.x)*exp(-abs(track.y)*129.-track.x*3.5));
    float theta=atan(p.y-.16,p.x);
    float haloSweep=pow(.5+.5*cos(theta*2.-clockTime*1.9),5.);
    c+=mix(vec3(.75,.39,1.),stroke,energy)*haloSweep*(.62*exp(-abs(r-1.54)*116.)+.18*exp(-abs(r-1.54)*12.));
 }
 float edge=abs(r-1.42);
 c+=stroke*(.043+.33*energy)*exp(-edge*8.);
 c+=stroke*energy*(.46*exp(-edge*154.)+.09*exp(-abs(r-1.51-.03*sin(clockTime*2.))*44.));
 if(emotion.z>.01)c+=emotion.z*flecks(p,4.2,clockTime*1.2,vec3(.62,1.,.86),dark)*2.;
 c=mix(c,stroke,(.06+.07*dark)*exp(-edge*205.));
 c+=stroke*.096*exp(-abs(r-1.55)*185.);
 if(mood>.01){
    vec2 h=p-vec2(0.,.16);
    float travel=clockTime*1.04;
    float spark=length(h-vec2(cos(travel)*1.42,sin(travel)*1.52));
    c+=mood*vec3(.42,1.,.83)*(exp(-spark*12.)+exp(-spark*46.));
 }
 vec2 q=vec2(p.x,(p.y+1.505)*6.8);
 float ring=length(q);
 c+=stroke*(.25*exp(-abs(ring-1.31)*40.)+.12*exp(-abs(ring-1.52)*24.));
 c=mix(c,stroke,.066*exp(-ring*ring*.63));
 float orb=length(vec2(q.x-1.31*cos(clockTime*1.51),q.y-1.31*sin(clockTime*1.51)));
 c+=stroke*(.38*exp(-orb*4.)+.82*exp(-orb*22.));
 float shadow=exp(-dot(q,q)*1.7);
 c=mix(c,vec3(.068,.028,.079),(.65+.33*dark)*shadow*(1.-jump*.65));
 if(fx>.5){
   // Polar lights behind the character, without textures or a particle simulation on the UI thread.
   float a=clockTime*.39;
   float v=p.y-.34*sin(2.4*p.x+a)-.18*cos(p.x*3.1-a*1.6)+.06;
   float curtain=.16+.045*cos(4.3*p.x+clockTime*.46);
   vec3 tintA=mix(vec3(.49,.19,.59),vec3(.1,.57,.99),mood);
   vec3 tintB=mix(vec3(.91,.27,.078),vec3(.34,.32,.96),mood);
   float trail=exp(-abs(v)*4.3)*curtain+exp(-abs(v+.12)*22.)*.06;
   c+=mix(tintA,tintB,.5+.5*sin(p.x*2.-a))*trail*(.51+dark);
   vec2 track=p-vec2(0.,.16);
   vec2 star=track-vec2(cos(a*1.7)*1.55,sin(a*1.7)*1.67);
   c+=vec3(1.,.66,.35)*(.44*exp(-length(star)*14.)+exp(-length(star)*72.));
   c+=mix(tintA,tintB,.5)*.32*exp(-abs(r-1.42-.035*sin(a*5.))*18.);
 }
 if (fx>.5){
   vec3 tint=mix(vec3(.81,.324,.19),vec3(.98,.76,.58),dark);
   c+=flecks(p,3.8,clockTime*.153,tint,dark);
   if(fx>1.5)c+=flecks(p,6.8,clockTime*.243,vec3(.64,.62,1.),dark);
   if(fx>2.5)c+=flecks(p,9.3,clockTime*.214,tint,dark)*.65;
   c=moon(c,p-vec2(1.253+.10*cos(clockTime*.62),1.018+.129*sin(clockTime*.96)),vec3(.94,.384,.18),.138);
   vec2 lilac=p-vec2(-1.34+.11*sin(clockTime*.52),-.37+.155*cos(clockTime*.88));
   c=mix(c,vec3(.702,.568,.994)+.22*clamp((-lilac.x+lilac.y)*9.,0.,1.),1.-smoothstep(.063,.07,length(lilac)));
 }

 outColor=vec4(mix(base,c,mask),1.);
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
   V w=nrm.cross(drift).unit()*(len*(.024f+.047f*randf()));
   V tip=p+(nrm*.78f+drift)*((.36f+.68f*randf())*len);
   auto k=(unsigned)vv.size();
   float tone=a.tone*(.71f+.54f*randf());
   V delta=a.delta+(b.delta-a.delta)*s+(c.delta-a.delta)*t;
   vv.push_back({p-w,nrm,tone,delta});vv.push_back({p+w,nrm,tone,delta});
   vv.push_back({tip,(nrm+drift*.36f).unit(),tone*1.27f,delta});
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
bool highResFleece(void* manager){
 GLint cap=0;glGetIntegerv(GL_MAX_TEXTURE_SIZE,&cap);
 if(cap<4096)return false;
 constexpr int N=4096;
 #ifdef __ANDROID__
 if(!manager)return false;
 AAsset* asset=AAssetManager_open(static_cast<AAssetManager*>(manager),"fleece.r8",AASSET_MODE_BUFFER);
 if(!asset)return false;
 const void* data=AAsset_getLength(asset)==N*N ? AAsset_getBuffer(asset):nullptr;
 #else
 FILE* file=fopen("app/src/main/assets/fleece.r8","rb");
 if(!file)return false;
 vector<unsigned char> detail(N*N);
 const void* data=fread(detail.data(),1,N*N,file)==N*N ? detail.data():nullptr;
 fclose(file);
 #endif
 if(data){
   GLuint tex;
   glGenTextures(1,&tex);glBindTexture(GL_TEXTURE_2D,tex);
   glTexImage2D(GL_TEXTURE_2D,0,GL_R8,N,N,0,GL_RED,GL_UNSIGNED_BYTE,data);
   glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
   glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR_MIPMAP_LINEAR);
   glGenerateMipmap(GL_TEXTURE_2D);
 }
 #ifdef __ANDROID__
 AAsset_close(asset);
 #endif
 return data && glGetError()==GL_NO_ERROR;
}
void yarnMap(){
 // A single-channel, non-periodic nap for low-memory and battery saver modes.
 constexpr int N=512;
 vector<unsigned char> map(N*N);
 unsigned seed=4444;
 auto noise=[&](){seed=1664525u*seed+1013904223u;return (seed>>8)/16777216.f-.5f;};
 for(int y=0;y<N;y++)for(int x=0;x<N;x++){
    float u=tau*x/N,v=tau*y/N;
    float wool=11*sin(4*u+11*v+sin(17*u+v))+7*cos(16*u-13*v+cos(11*u));
    map[y*N+x]=(unsigned char)(124+wool+88*noise());
 }
 for(int i=0;i<28000;i++){
    int x=(int)((noise()+.5f)*N),y=(int)((noise()+.5f)*N);
    float tilt=noise(),tone=92*noise();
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
const V red{1,.337f,.082f},darkred{.77f,.168f,.051f},fur{.148f,.126f,.141f},cream{1,.906f,.757f};
#include "plush.inc"

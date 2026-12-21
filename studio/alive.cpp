// GLES 3. The four supplied plates stay in their original colour space.
// A skinned relief mesh gives the hood, chest and raised paw different pivots.
#include <GLES3/gl3.h>
#include <algorithm>
#include <cmath>
#include <vector>
#include <cstdio>
#ifdef __ANDROID__
#include <jni.h>
#include <android/log.h>
#define REPORT(s) __android_log_print(ANDROID_LOG_ERROR,"WoomiGL","%s",s)
#else
#define REPORT(s) std::fprintf(stderr,"%s\n",s)
#endif

namespace {
const char* skyVertex = R"gl(#version 300 es
out vec2 uv;
void main(){
    uv=vec2(float((gl_VertexID<<1)&2),float(gl_VertexID&2));
    gl_Position=vec4(uv*vec2(2.,-2.)+vec2(-1.,1.),0.,1.);
}
)gl";
const char* skyFragment=R"gl(#version 300 es
precision highp float;
in vec2 uv;
uniform sampler2D dusk, lights;
uniform vec4 sky; // time, aurora, parallax, aspect relative to the landscape
uniform vec4 tint;
uniform vec2 floorSize;
out vec4 pixel;
void main(){
    float t=sky.x;
    vec2 p=uv;
    float band=smoothstep(0.,.10,p.y)*(1.-smoothstep(.56,.74,p.y));
    p.x+=band*(.012*sin(t*.23)+sky.z*.058);
    // Keep the round planets independent of the vertical safe-area expansion.
    float y=p.y*.876+.124*smoothstep(.77,1.,p.y);
    float moon=p.y-.591;
    float saturn=p.y-.132;
    float ratio=clamp(sky.w,.58,1.8);
    y+=(ratio-.876)*(saturn*exp(-saturn*saturn*95.)+moon*exp(-moon*moon*123.));
    float moonMask=1.-smoothstep(.05,.13,length(p-vec2(.18,.591)));
    float ringMask=1.-smoothstep(.09,.17,length(p-vec2(.836,.132)));
    vec2 st=vec2(p.x,y+.005*band*sin(.36*t+p.x*3.));
    vec3 c=texture(dusk,st).rgb;
    if(sky.y>.001){
        vec2 wind=vec2(.013*sin(t*.26+p.y*7.),.016*sin(t*.31+p.x*8.))*band*(1.-max(ringMask,moonMask));
        c=mix(c,texture(lights,st+wind).rgb,sky.y);
    }
    float twinkle=.06*sin(t*1.36+p.x*44.+p.y*72.);
    c*=1.+twinkle*band*smoothstep(.38,.85,c.r);
    c.r+=tint.a*.085*band;
    vec2 feet=(p-vec2(.5,.923))/floorSize;
    c*=1.-.76*exp(-dot(feet,feet));
    float vignette=smoothstep(0.,.088,p.y)*(1.-smoothstep(.905,1.,p.y));
    pixel=vec4(mix(tint.rgb,c,vignette),1.);
}
)gl";
const char* starVertex=R"gl(#version 300 es
uniform vec3 clockScale;
out float intensity;
void main(){
    float id=float(gl_VertexID);
    float z=fract(id*.381966);
    float time=clockScale.x*(.12+.17*z);
    vec2 p=vec2(fract(id*.754877),.08+.58*fract(id*.56984));
    p+=vec2(.018*sin(id+time)+.07*z*clockScale.z,.028*cos(id*1.62+time*.65));
    intensity=.24+.19*sin(id*4.+time*3.6);
    gl_Position=vec4(p*vec2(2.,-2.)+vec2(-1.,1.),0.,1.);
    gl_PointSize=(2.1+4.6*z*z)*clockScale.y;
}
)gl";
const char* starFragment=R"gl(#version 300 es
precision highp float;
in float intensity;
out vec4 pixel;
void main(){
    vec2 r=gl_PointCoord*2.-1.;
    float a=max(0.,1.-length(r));
    pixel=vec4(.82,.78,1.,1.)*intensity*a*a;
}
)gl";
const char* plushVertex=R"gl(#version 300 es
precision highp float;
layout(location=0) in vec2 source;
out vec2 uv;
uniform vec4 body; // breath, yaw, lean, nod
uniform vec4 arm;  // lift, pull, reach, greeting
uniform vec3 fit;
mat2 turn(float a){float c=cos(a),s=sin(a);return mat2(c,s,-s,c);}
void main(){
    uv=source;
    vec2 p=source*vec2(1122.,1402.);
    float head=1.-smoothstep(666.,864.,p.y);
    float torso=1.-smoothstep(948.,1220.,p.y);
    float middle=1.-smoothstep(0.,420.,abs(p.y-900.));
    vec2 q=p-vec2(561.,790.);
    vec2 sphere=(p-vec2(561.,460.))/vec2(478.,436.);
    float depth=sqrt(max(0.,1.-dot(sphere,sphere)))*335.;
    float angle=body.y*.32;
    vec2 neck=turn(body.z*.32)*(vec2(q.x*cos(angle)+depth*sin(angle),q.y+body.w*depth*.046));
    p+=head*(neck-q+vec2(0.,body.w*18.));
    // Soft shoulders rise with inhalation. The soles remain planted.
    p.x+=q.x*middle*(body.x*.014-arm.y*.085);
    p.y-=torso*(body.x*12.+arm.x*17.);
    p.y-=head*body.x*4.;
    vec2 paw=vec2(449.,902.);
    vec2 other=vec2(720.,902.);
    float left=1.-smoothstep(58.,238.,distance(p,paw));
    float right=1.-smoothstep(63.,230.,distance(p,other));
    p.y+=left*(arm.y*102.-arm.z*11.+body.x*3.);
    p.y+=right*(arm.y*102.-arm.z*20.+body.x*4.)*(1.-fit.z);
    vec2 shoulder=vec2(771.,890.);
    vec2 forearm=p-shoulder;
    float cuff=smoothstep(698.,891.,p.x)*(1.-smoothstep(741.,942.,p.y))*smoothstep(462.,615.,p.y);
    p+=cuff*(turn(arm.w)*forearm-forearm);
    vec2 screen=(p-vec2(561.,1376.))/1402.*fit.xy+vec2(.5,.923);
    gl_Position=vec4(screen*vec2(2.,-2.)+vec2(-1.,1.),0.,1.);
}
)gl";
const char* plushFragment=R"gl(#version 300 es
precision highp float;
in vec2 uv;
out vec4 pixel;
uniform sampler2D plush, hello;
uniform vec4 eyes; // gaze x,y, blink, wink
uniform float pose;
const vec2 extent=vec2(1122.,1402.);
vec4 sampleEye(sampler2D art,vec2 center,vec2 radius,bool rightEye){
    vec2 d=(uv*extent-center)/radius;
    float r=dot(d,d);
    if(r>1.36)return texture(art,uv);
    // Roll the textured eye around its centre, fixing its outside contour.
    float rim=1.-smoothstep(.39,.96,r);
    vec2 gaze=eyes.xy*vec2(.185,-.185)*rim;
    vec4 iris=texture(art,uv-gaze*radius/extent);
    float blink=max(eyes.z,rightEye?eyes.w:0.);
    if(blink<.001)return iris;
    // Texture for the lids comes from the same face just above each eye.
    vec4 lid=texture(art,(center+vec2(d.x*64.,-125.+d.y*28.))/extent);
    float seam=d.y+.15*(1.-d.x*d.x)-.067;
    float aperture=1.22*(1.-blink)*sqrt(max(.001,1.035-d.x*d.x));
    float close=smoothstep(aperture-.075,aperture+.018,abs(seam))*smoothstep(0.,.18,blink)*(1.-smoothstep(1.04,1.35,r));
    lid.rgb*=.94-.52*(1.-smoothstep(.014,.068,abs(seam)));
    return mix(iris,lid,close);
}
// Project the raised sleeve around its shoulder as the elbow comes forward.
// The second image supplies the uncovered drawcord. Keep one pair of eyes
// through the turn by closing the lids while changing the eye plate.
float sleeve(vec2 p, vec3 rgb){
    vec2 q=p-vec2(905.,660.);
    float palm=1.-smoothstep(.90,1.08,length(q/vec2(84.,83.)));
    float fur=1.-smoothstep(.18,.55,rgb.r);
    float thumb=(1.-smoothstep(21.,34.,distance(p,vec2(851.,645.))));
    float tips=1.-smoothstep(60.,74.,distance(p,vec2(926.,650.)));
    float hand=max(max(palm,thumb),tips)*fur;
    float cuffY=740.+(p.x-912.)*.25-.004*(p.x-912.)*(p.x-912.);
    float cuff=smoothstep(cuffY-28.,cuffY-10.,p.y);
    float border=790.-.95*(p.y-710.);
    float arm=smoothstep(border-12.,border+10.,p.x)*cuff;
    float low=1.-smoothstep(103.,162.,length((p-vec2(826.,789.))*vec2(1.,.89)));
    return clamp(max(hand,arm*low),0.,1.);
}
vec4 liftArm(vec2 p,vec4 a,vec4 b,float f){
    vec2 pivot=vec2(820.,838.);
    float angle=(1.-f)*2.53;
    float c=cos(angle),s=sin(angle);
    vec2 q=mat2(c,s,-s,c)*(p-pivot);
    // Perspective foreshortening at the start of the lift.
    float foreshorten=.63+.37*f;
    vec2 axis=vec2(.427,-.904);
    q+=axis*dot(axis,q)*(1./foreshorten-1.);
    vec2 samplePos=pivot+q;
    vec4 forearm=texture(hello,samplePos/extent);
    float useArm=sleeve(samplePos,forearm.rgb)*smoothstep(.012,.13,f);
    float reveal=smoothstep(570.,627.,p.x)*smoothstep(738.,807.,p.y);
    float shoulder=1.-smoothstep(753.,805.,p.y);
    float under=mix(f,smoothstep(.008,.15,f),reveal);
    float cut=sleeve(p,b.rgb);
    under=mix(under,0.,max(cut,shoulder)*smoothstep(721.,817.,p.x)*(1.-smoothstep(.85,1.,f)));
    vec4 base=mix(a,b,under);
    return forearm*useArm+base*(1.-forearm.a*useArm);
}
void main(){
    vec4 a=vec4(0.),b=vec4(0.);
    if(pose<.999){
        bool rightEye=uv.x>585./1122.;
        a=sampleEye(plush,rightEye?vec2(668.,539.):vec2(493.,543.),
            rightEye?vec2(72.,86.):vec2(81.,91.),rightEye);
    }
    if(pose>.001){
        bool rightEye=uv.x>570./1122.;
        b=sampleEye(hello,rightEye?vec2(662.,533.):vec2(475.,538.),
            rightEye?vec2(82.,87.):vec2(84.,90.),rightEye);
    }
    if(pose>.001 && pose<.999){
        vec2 p=uv*extent;
        float face=1.-smoothstep(1.,1.22,length((p-vec2(568.,535.))/vec2(192.,104.)));
        float blend=mix(pose,smoothstep(.41,.59,pose),face);
        pixel=(p.x>538. && p.y>450.)?liftArm(p,a,b,blend):mix(a,b,blend);
    }else pixel=pose>.5?b:a;
}
)gl";
GLuint program(const char* vs,const char* fs) {
    GLuint p=glCreateProgram();
    for(auto type:{GL_VERTEX_SHADER,GL_FRAGMENT_SHADER}){
        auto shader=glCreateShader(type);
        auto source=type==GL_VERTEX_SHADER?vs:fs;
        glShaderSource(shader,1,&source,nullptr);
        glCompileShader(shader);
        GLint ok=0;
        glGetShaderiv(shader,GL_COMPILE_STATUS,&ok);
        if(!ok){char err[2048];glGetShaderInfoLog(shader,sizeof err,nullptr,err);REPORT(err);}
        glAttachShader(p,shader);glDeleteShader(shader);
    }
    glLinkProgram(p);
    GLint ok=0;
    glGetProgramiv(p,GL_LINK_STATUS,&ok);
    if(!ok){char err[2048];glGetProgramInfoLog(p,sizeof err,nullptr,err);REPORT(err);}
    return p;
}
struct Stage {
    GLuint stars=program(starVertex,starFragment),sky=program(skyVertex,skyFragment), hero=program(plushVertex,plushFragment);
    GLuint vao{},vbo{},ibo{};
    GLint clockScale,env,shade,ground,body,arm,fit,eyes,pose;
    int count;
    Stage(){
        clockScale=glGetUniformLocation(stars,"clockScale");
        glUseProgram(sky);
        glUniform1i(glGetUniformLocation(sky,"dusk"),0);
        glUniform1i(glGetUniformLocation(sky,"lights"),1);
        env=glGetUniformLocation(sky,"sky");shade=glGetUniformLocation(sky,"tint");ground=glGetUniformLocation(sky,"floorSize");
        glUseProgram(hero);
        glUniform1i(glGetUniformLocation(hero,"plush"),2);
        glUniform1i(glGetUniformLocation(hero,"hello"),3);
        body=glGetUniformLocation(hero,"body");arm=glGetUniformLocation(hero,"arm");
        fit=glGetUniformLocation(hero,"fit");eyes=glGetUniformLocation(hero,"eyes");pose=glGetUniformLocation(hero,"pose");
        constexpr int nx=64,ny=80;
        std::vector<float> points;
        std::vector<GLushort> triangles;
        for(int j=0;j<=ny;j++)for(int i=0;i<=nx;i++){
            points.push_back(float(i)/nx);points.push_back(float(j)/ny);
            if(i==nx||j==ny)continue;
            int a=j*(nx+1)+i,b=a+nx+1;
            for(int k:{a,b,a+1,b,b+1,a+1})triangles.push_back(k);
        }
        count=triangles.size();
        glGenVertexArrays(1,&vao);glBindVertexArray(vao);
        glGenBuffers(1,&vbo);glBindBuffer(GL_ARRAY_BUFFER,vbo);
        glBufferData(GL_ARRAY_BUFFER,points.size()*sizeof(float),points.data(),GL_STATIC_DRAW);
        glEnableVertexAttribArray(0);glVertexAttribPointer(0,2,GL_FLOAT,GL_FALSE,0,nullptr);
        glGenBuffers(1,&ibo);glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,ibo);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER,triangles.size()*sizeof(GLushort),triangles.data(),GL_STATIC_DRAW);
        glBindVertexArray(0);
    }
    void draw(int w,int h,const float* a) {
        float aspect=float(w)/h, height=std::min(.92f,.976f*aspect);
        float visible=a[13]<0.f?0.f:1.f;
        glViewport(0,0,w,h);
        glDisable(GL_BLEND);glUseProgram(sky);
        glUniform4f(env,a[21],a[7],a[24],1.5f/aspect);
        glUniform4f(shade,a[10],a[11],a[12],a[20]);
        glUniform2f(ground,.001f+visible*height/aspect*.276f,.046f*height);
        glDrawArrays(GL_TRIANGLES,0,3);
        if(a[13]!=1.f){
            glEnable(GL_BLEND);glBlendFunc(GL_ONE,GL_ONE);
            glUseProgram(stars);
            glUniform3f(clockScale,a[21],w/610.f,a[24]);
            glDrawArrays(GL_POINTS,0,54);
        }
        if(!visible)return;
        glEnable(GL_BLEND);glBlendFunc(GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
        glUseProgram(hero);
        float breath=std::sin(a[0]*2.46f)*a[22];
        glUniform4f(body,breath,a[1],a[2],a[18]);
        glUniform4f(arm,a[5],a[6],a[9],a[23]);
        glUniform3f(fit,height/aspect,height,a[14]);
        float closed=std::clamp(1.58f-3.20f*std::abs(a[14]-.50f),0.f,1.f);
        glUniform4f(eyes,a[3],a[4],std::max({a[16],a[15],closed}),a[17]);
        glUniform1f(pose,a[14]);
        glBindVertexArray(vao);
        glDrawElements(GL_TRIANGLES,count,GL_UNSIGNED_SHORT,nullptr);
        glBindVertexArray(0);
    }
    void release(){
        glDeleteProgram(stars);glDeleteProgram(sky);glDeleteProgram(hero);
        glDeleteVertexArrays(1,&vao);glDeleteBuffers(1,&vbo);glDeleteBuffers(1,&ibo);
    }
};
}
#ifdef __ANDROID__
extern "C" JNIEXPORT jlong JNICALL Java_io_woomi_vpn_Theatre_initScene(JNIEnv*,jobject){
    return reinterpret_cast<jlong>(new Stage());
}
extern "C" JNIEXPORT void JNICALL Java_io_woomi_vpn_Theatre_destroyScene(JNIEnv*,jobject,jlong id,jboolean current){
    Stage* stage=reinterpret_cast<Stage*>(id);
    if(current)stage->release();
    delete stage;
}
extern "C" JNIEXPORT void JNICALL Java_io_woomi_vpn_Theatre_frame(JNIEnv* e,jobject,jlong id,jint w,jint h,jfloatArray params){
    float a[25];e->GetFloatArrayRegion(params,0,25,a);
    reinterpret_cast<Stage*>(id)->draw(w,h,a);
}
#endif

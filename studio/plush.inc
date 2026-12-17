struct Studio{
 Mesh hood,body,face,foot,sleeve,cuff,orb,tassel,plain,cord;
 GLuint obj,bg;GLint tr,dye,closing;
 Studio(){
  obj=program(vert,frag);bg=program(flat,sky);
  tr=glGetUniformLocation(obj,"tr");dye=glGetUniformLocation(obj,"dye");closing=glGetUniformLocation(obj,"morph");
  orb.surface(44,26,ball);plain.surface(14,10,ball);
  face.surface(62,34,[](float u,float v){
    auto a=ball(u,v);
    a.tone=.56f+.44f*sat(a.p.z);
    return a;
  },24000,.066f);
  foot.surface(38,23,ball,6200,.084f);
  hood.surface(120,72,[](float u,float v){
    // Parametric cross sections from the inner lining to the rear pole.
    const V keys[]={{.81,.60,.25},{.82,.64,.48},{.865,.71,.72},{.94,.79,.868},{1.025,.87,.89},{1.08,.94,.822},{1.137,1,.65},{1.125,1,.515},{1.132,1,.35},{1.116,.97,.20},{1.047,.89,-.11},{.88,.75,-.428},{.55,.454,-.635},{.001,.001,-.73}};
    V r=curve(keys,v);
    float x=sin(u),y=-cos(u),k=sat((.68f-v)*2.1f);
    float flute=.015f*sin(8*u+5*v)+.012f*cos(15*u-2*v);
    float seam=exp(-sq(x*49))*sat(y*12);
    float peak=sq(sq(max(0.f,y)));
    float pinch=exp(-sq(x*4.6f))*max(-y,0.f);
    V p={r.x*x*(1-.12f*y+flute)-.109f*peak*(1-k*.42f)*r.y,
      .13f+y*r.y*(.934f+.139f*y+flute)+.081f*peak*r.y-.14f*k-.105f*pinch*k,
      r.z-.224f*x*x*k+.019f*cos(6*u+v*5)*r.y-.014f*seam};
    p.y-=.279f*max(y,0.f)*k;
    float shade=sat((v-.072f)*6.36f);
    float ao=(.29f+.73f*shade)*(.96f+.041f*cos(v*31.f))*(1-.22f*seam);
    V delta={-.48f*p.x*k,(-.108f-p.y)*k*.62f,.095f*k+.046f*k*cos(16*u)};
    return Vertex{p,{},ao,delta};
  },46000,.027f,true);
  body.surface(88,62,[](float u,float v){
    const V keys[]={{.01,-1.33,1},{.51,-1.31,.86},{.75,-1.25,1},{.77,-1.13,.91},{.90,-1.063,1},{.91,-.966,1},{.86,-.90,.89},{.897,-.83,1},{.88,-.73,1},{.842,-.665,.93},{.852,-.52,1},{.782,-.321,1},{.804,-.224,.85},{.83,-.105,1},{.697,.002,.82},{.002,.08,1}};
    V r=curve(keys,v);
    float x=sin(u),z=cos(u);
    float rib=v<.21f?.011f*cos(83*u):.0f;
    float rad=r.x*(1+rib+.016f*cos(7*u+6*v));
    float wave=.025f*sin(u*3+v*5)+.013f*sin(6*u+v*13);
    return Vertex{{x*rad,r.y+wave,z*rad*.858f},{},r.z*(.97f-.35f*sat(2.4f*(r.y+.58f)))+rib*5,{}};
  },18200,.027f);
  sleeve.surface(48,28,[](float u,float v){
    auto a=ball(u,v);
    float rib=.072f*exp(-sq((a.p.y+.335f)*10));
    a.p.x*=1-rib;a.p.z*=1-rib;a.tone=.93f-rib*2;
    return a;
  },6500,.064f);
  cuff.surface(112,16,[](float u,float v){
    float rad=.86f+.12f*sin(pi*v)+.037f*cos(28*u);
    return Vertex{{rad*sin(u),v*2-1,rad*cos(u)},{},.925f+.083f*cos(28*u),{}};
  });
  tassel.surface(60,12,[](float u,float v){
    float d=cos(17*u+v*1.5f),r=(1.34f-v*.88f)*(1+.09f*d);
    return Vertex{{r*sin(u),v*2-1+.097f*d,r*cos(u)},{},.88f+.119f*d,{}};
  });
  cord.surface(16,6,[](float u,float v){
    float d=cos(3*u+v*5);
    return Vertex{{cos(u)*(1+.088f*d),sin(u)*(1+.088f*d),2*v-1},{},.92f+.079f*d,{}};
  });
 }
 void draw(const Mesh& mesh,Frame f,V color,int kind=1,float morph=0){
    float m[16]={f.x.x,f.x.y,f.x.z,0,f.y.x,f.y.y,f.y.z,0,f.z.x,f.z.y,f.z.z,0,f.p.x,f.p.y,f.p.z,1};
    glUniformMatrix4fv(tr,1,GL_FALSE,m);glUniform4f(dye,color.x,color.y,color.z,kind);glUniform1f(closing,morph);
    glBindVertexArray(mesh.vao);glDrawArrays(GL_TRIANGLES,0,mesh.count);
 }
 void bead(Frame f,V c,V radii,V color,int mat=1){
    draw(plain,f.shift(c).scale(radii.x,radii.y,radii.z),color,mat);
 }
 void line(Frame f,V a,V b,float r,V color){
    V pad=(b-a).unit()*.008f;
    draw(cord,f.tube(a-pad,b+pad,r),color,0);
 }
 void render(int w,int h,float t,float yaw,float tilt,float eyeX,float eyeY,float touch,float pull,float linked,float busy,float wave,V base,float fx=2){
    glViewport(0,0,w,h);glEnable(GL_DEPTH_TEST);glDepthFunc(GL_LEQUAL);
    glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
    float unit=min(w/3.38f,h/3.94f);
    float jump=touch*.101f;
    auto mode=[&](GLuint p){
        glUseProgram(p);glUniform2f(glGetUniformLocation(p,"view"),unit*2.f/w,unit*2.f/h);
        glUniform1f(glGetUniformLocation(p,"mood"),linked);
    };
    mode(bg);glDisable(GL_DEPTH_TEST);glBindVertexArray(0);
    glUniform1f(glGetUniformLocation(bg,"clockTime"),t);glUniform1f(glGetUniformLocation(bg,"fx"),fx);
    glUniform3f(glGetUniformLocation(bg,"base"),base.x,base.y,base.z);
    glUniform1f(glGetUniformLocation(bg,"jump"),touch);glDrawArrays(GL_TRIANGLES,0,3);
    glEnable(GL_DEPTH_TEST);mode(obj);
    float breath=sin(t*2.7f),twist=sin(t*3.1f);
    float snug=sat(pull+linked+busy*(.49f+.14f*twist));
    Frame root=Frame{}.shift({0,jump,0}).ry(yaw).rz(-yaw*.034f+.04f*wave);
    Frame chest=root.shift({0,-1.29f,0}).scale(1,1+breath*.017f+touch*.016f,1).shift({0,1.29f,0});
    Frame head=chest.shift({0,.472f,.015f}).rz(tilt+.119f*wave+.029f*twist+.04f*busy-.021f)
        .ry(.081f*eyeX+.12f*busy*twist).rx(eyeY*-.078f+.12f*snug);
    draw(body,chest,red);
    for(float side:{-1.f,1.f})
        draw(foot,root.shift({side*.502f,-1.165f,.562f}).rz(-side*.28f).scale(.352f,.321f,.369f),fur,2);
    draw(orb,chest.shift({0,-.077f,-.044f}).scale(.91f,.228f,.669f),darkred);
    draw(sleeve,head.shift({0,-.153f,-.187f}).scale(.969f,.734f,.668f),red);
    draw(face,head.shift({0,-.013f,.04f}).scale(.906f,.767f,.733f),fur,2);
    draw(hood,head,red,1,snug);
    float blink=sat(1.f-abs(remainder(t+1.8f,4.12f))*10.f);
    for(float side:{-1.f,1.f}){
      Frame eye=head.shift({side*(.244f-.093f*snug),-.044f-.042f*snug,.76f})
        .ry(side*.163f).scale(1-.372f*snug,(1-.452f*snug)*(1-.946f*blink),1-.251f*snug);
      draw(orb,eye.scale(.21f,.239f,.183f),{1,.932f,.815f},0);
      Frame iris=eye.ry(eyeX*.36f-side*.296f).rx(-.08f-eyeY*.38f).shift({0,0,.165f});
      draw(orb,iris.scale(.102f,.121f,.05f),{.063f,.045f,.059f},3);
      bead(iris,{-.032f,.05f,.046f},{.025f,.025f,.009f},{1,.994f,.95f},4);
      bead(iris,{.038f,.006f,.049f},{.01f,.009f,.005f},{.84f,.81f,.82f},4);
      float hi=side>0?wave:0;
      Frame arm=chest.shift({side*.638f,-.362f,.205f}).rz(side*(.298f*snug+.051f*breath+hi*(1.9f+.29f*sin(t*16))))
        .ry(side*.235f*snug).rx(-.98f+.23f*hi);
      draw(sleeve,arm.shift({0,-.169f,0}).scale(.345f,.49f,.342f),red);
      draw(cuff,arm.shift({0,-.502f,0}).scale(.26f,.093f,.263f),darkred);
      draw(foot,arm.shift({0,-.702f,0}).scale(.183f,.208f,.189f),fur,2);
      V start={side*(.18f-.085f*snug),-.121f,.898f};
      V end={side*(.254f+.571f*pull+.509f*busy-.092f*linked)+.046f*twist,-.91f+.262f*pull+.34f*busy+.41f*linked,.974f};
      bead(chest,start,{.067f,.065f,.052f},darkred,0);
      V previous=start;
      for(int j=1;j<=16;j++){
         float u=j/16.f;
         V p=mix(start,end,u)+V{side*(.041f+.016f*twist),-.087f*pull,.033f}*sin(u*pi);
         line(chest,previous,p,.032f,cream);
         previous=p;
      }
      bead(chest,end,{.065f,.055f,.065f},cream,0);
      draw(tassel,chest.shift(end).rz(.16f*twist+side*.11f).shift({0,-.102f,0}).scale(.061f,.063f,.064f),cream,0);
      if(linked>.015f){
        V last={0,-.19f,.947f};
        for(int i=1;i<=29;i++){
           float u=i*tau/29;
           V p={side*(1-cos(u))*.174f*linked,-.19f+sin(u)*.102f*linked,.952f+.045f*sin(u)};
           line(chest,last,p,.036f*linked,cream);last=p;
        }
      }
    }
    if(linked>.015f)bead(chest,{0,-.19f,.987f},{.078f*linked,.076f*linked,.078f*linked},cream,0);
 }
};
}
#ifdef __ANDROID__
extern "C" JNIEXPORT jlong JNICALL Java_io_woomi_vpn_Theatre_initScene(JNIEnv*,jobject){
 return reinterpret_cast<jlong>(new Studio);
}
extern "C" JNIEXPORT void JNICALL Java_io_woomi_vpn_Theatre_destroyScene(JNIEnv*,jobject,jlong id){ delete reinterpret_cast<Studio*>(id); }
extern "C" JNIEXPORT void JNICALL Java_io_woomi_vpn_Theatre_frame(JNIEnv* env,jobject,jlong id,jint w,jint h,jfloatArray args){
 float a[14];env->GetFloatArrayRegion(args,0,14,a);
 reinterpret_cast<Studio*>(id)->render(w,h,a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8],a[9],{a[10],a[11],a[12]},a[13]);
}
#endif

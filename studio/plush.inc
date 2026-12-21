Vertex hoodPoint(float u,float v){
    // Parametric cross sections from the inner lining to the rear pole.
    const V keys[]={{.81,.60,.25},{.82,.64,.48},{.865,.71,.72},{.94,.79,.868},{1.025,.87,.89},{1.08,.94,.822},{1.137,1,.65},{1.125,1,.515},{1.132,1,.35},{1.116,.97,.20},{1.047,.89,-.11},{.88,.75,-.428},{.55,.454,-.635},{.001,.001,-.73}};
    V r=curve(keys,v);
    float x=sin(u),y=-cos(u),k=sat((.68f-v)*2.1f);
    float flute=.021f*sin(8*u+5*v)+.012f*cos(15*u-2*v);
    float seam=exp(-sq(x*49))*sat(y*12);
    float peak=sq(sq(max(0.f,y)));
    float pinch=exp(-sq(x*4.6f))*max(-y,0.f);
    V p={r.x*x*(1-.12f*y+flute)-.109f*peak*(1-k*.42f)*r.y,
      .13f+y*r.y*(.934f+.139f*y+flute)+.081f*peak*r.y-.14f*k-.105f*pinch*k,
      r.z-.224f*x*x*k+.019f*cos(6*u+v*5)*r.y-.014f*seam};
    p.y-=.279f*max(y,0.f)*k;
    // Rolled edge, recessed channels and a seam sewn through the outer layer.
    float fold=exp(-sq((v-.282f)*21.f));
    float rim=exp(-sq((v-.365f)*39.f));
    float thread=exp(-sq((v-.346f)*41.f))*(.5f+.5f*cos(u*70));
    p.z+=.068f*fold-.038f*rim;
    float foldLine=sin(13*u+v*10+3*sin(2*u));
    float gathers=(.52f+.48f*foldLine)*(.52f+.48f*foldLine)*(.5f-.5f*y);
    p.z-=.051f*gathers*r.y;
    p.x+=.035f*x*gathers;
    p.y+=.023f*y*fold;
    float shade=sat((v-.072f)*6.36f);
    float ao=(.29f+.73f*shade)*(.96f+.041f*cos(v*31.f))*(1-.22f*seam);
    ao*=1.f+.093f*fold-.31f*rim+.43f*thread-.18f*gathers;
    V delta={-.48f*p.x*k,(-.108f-p.y)*k*.62f,.095f*k+.069f*k*cos(16*u)};
    return Vertex{p,{},ao,delta};
}
struct Studio{
 Mesh hood,body,face,foot,sleeve,cuff,orb,tassel,plain,cord,ring,mitten;
 GLint path;int quality=2;
 GLuint obj,bg;GLint tr,dye,closing;
 Studio(void* manager=nullptr){
  if(!highResFleece(manager))yarnMap();
  obj=program(vert,frag);bg=program(flat,sky);
  tr=glGetUniformLocation(obj,"tr");dye=glGetUniformLocation(obj,"dye");closing=glGetUniformLocation(obj,"morph");
  path=glGetUniformLocation(obj,"path[0]");
  orb.surface(32,20,ball);plain.surface(14,10,ball);
  ring.surface(32,10,[](float u,float v){
    float r=1+.205f*cos(tau*v);
    return Vertex{{r*cos(u),r*sin(u),.205f*sin(tau*v)},{},.94f+.06f*cos(tau*v),{}};
  });
  mitten.surface(26,16,ball,1000,.11f);
  face.surface(62,34,[](float u,float v){
    auto a=ball(u,v);
    a.tone=.56f+.44f*sat(a.p.z);
    return a;
  },14200,.095f);
  foot.surface(38,23,ball,4900,.147f);
  hood.surface(108,60,hoodPoint,34000,.065f,true);
  body.surface(88,62,[](float u,float v){
    const V keys[]={{.01,-1.33,1},{.51,-1.31,.86},{.75,-1.25,1},{.77,-1.13,.91},{.90,-1.063,1},{.91,-.966,1},{.86,-.90,.89},{.897,-.83,1},{.88,-.73,1},{.842,-.665,.93},{.852,-.52,1},{.782,-.321,1},{.804,-.224,.85},{.83,-.105,1},{.697,.002,.82},{.002,.08,1}};
    V r=curve(keys,v);
    float x=sin(u),z=cos(u);
    float rib=v<.21f?.011f*cos(83*u):.0f;
    float rad=r.x*(1+rib+.016f*cos(7*u+6*v));
    float wave=.025f*sin(u*3+v*5)+.013f*sin(6*u+v*13);
    return Vertex{{x*rad,r.y+wave,z*rad*.858f},{},r.z*(.97f-.35f*sat(2.4f*(r.y+.58f)))+rib*5,{}};
  },9500,.057f);
  sleeve.surface(48,28,[](float u,float v){
    auto a=ball(u,v);
    float rib=.091f*exp(-sq((a.p.y+.335f+.12f*a.p.x)*10))+.058f*exp(-sq((a.p.y-.06f-.12f*a.p.z)*11));
    a.p.y+=.035f*cos(6*u)*sin(pi*v);
    a.p.x*=1-rib;a.p.z*=1-rib;a.tone=.93f-rib*2;
    return a;
  },3300,.113f);
  cuff.surface(96,10,[](float u,float v){
    float rad=.86f+.12f*sin(pi*v)+.037f*cos(24*u);
    return Vertex{{rad*sin(u),v*2-1,rad*cos(u)},{},.925f+.083f*cos(24*u),{}};
  });
  tassel.surface(60,12,[](float u,float v){
    float d=cos(17*u+v*1.5f),r=(1.34f-v*.88f)*(1+.09f*d);
    return Vertex{{r*sin(u),v*2-1+.097f*d,r*cos(u)},{},.88f+.119f*d,{}};
  });
  cord.surface(15,35,[](float u,float v){
    float d=cos(3*u+v*52);
    return Vertex{{cos(u)*(1+.088f*d),sin(u)*(1+.088f*d),v},{},.88f+.12f*d,{}};
  });
 }
 void draw(const Mesh& mesh,Frame f,V color,int kind=1,float morph=0){
    float m[16]={f.x.x,f.x.y,f.x.z,0,f.y.x,f.y.y,f.y.z,0,f.z.x,f.z.y,f.z.z,0,f.p.x,f.p.y,f.p.z,1};
    glUniformMatrix4fv(tr,1,GL_FALSE,m);glUniform4f(dye,color.x,color.y,color.z,kind);glUniform1f(closing,morph);
    glBindVertexArray(mesh.vao);int count=mesh.skin+(mesh.count-mesh.skin)*(quality<=1?1:quality==2?2:3)/3;
    glDrawArrays(GL_TRIANGLES,0,count-count%3);
 }
 void bead(Frame f,V c,V radii,V color,int mat=1){
    draw(plain,f.shift(c).scale(radii.x,radii.y,radii.z),color,mat);
 }
 void rope(Frame f,V a,V b,V c,V d){
    float pts[]={a.x,a.y,a.z,b.x,b.y,b.z,c.x,c.y,c.z,d.x,d.y,d.z};
    glUniform3fv(path,4,pts);
    draw(cord,f,cream,6);
 }
 void render(int w,int h,float t,float yaw,float tilt,float eyeX,float eyeY,float touch,float pull,float linked,float busy,float wave,V base,float fx=2,float sidePull=0,float pet=0,float blinkNow=0,float wink=0,float bow=0,float victory=0,float error=0,float skyTime=-1){
    glViewport(0,0,w,h);glEnable(GL_DEPTH_TEST);glDepthFunc(GL_LEQUAL);
    glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
    float unit=min(w/3.42f,h/4.14f);
    float jump=touch*.131f+.026f*pet+.037f*sin(t*2.50f)-.056f;
    auto mode=[&](GLuint p){
        glUseProgram(p);glUniform2f(glGetUniformLocation(p,"view"),unit*2.f/w,unit*2.f/h);
        glUniform1f(glGetUniformLocation(p,"mood"),linked);
    };
    quality=int(fx);
    mode(obj);
    float breath=sin(t*2.7f),twist=sin(t*3.1f);
    float snug=sat(pull*.76f+linked*.18f+busy*(.51f+.096f*twist));
    Frame root=Frame{}.shift({0,jump,0}).ry(yaw).rz(-sin(yaw)*.034f+.04f*wave);
    Frame chest=root.shift({0,-1.29f,0}).scale(1,1+breath*.021f+touch*.016f,1).shift({0,1.29f,0});
    auto alignHead=[&](Frame base){return base.shift({0,.472f,.015f}).rz(tilt+.119f*wave+.019f*twist+.04f*busy-.021f+.149f*pet*eyeX)
        .ry(.081f*eyeX+.12f*busy*twist).rx(eyeY*-.078f+.12f*snug+.21f*bow-.09f*touch);};
    Frame head=alignHead(chest), collar=alignHead(Frame{});
    draw(body,chest,red);
    // Folded fleece pocket with a woven tab and two rows of topstitching.
    Frame pocket=chest.shift({0,-.791f,.699f});
    draw(orb,pocket.scale(.495f,.241f,.129f),{.86f,.176f,.052f});
    draw(orb,pocket.shift({0,.019f,.007f}).scale(.493f,.224f,.132f),red);
    for(int i=-4;i<=4;i++) {
        float x=.071f*i;
        bead(pocket,{x,-.154f+.235f*x*x,.098f-.09f*x*x},{.022f,.005f,.006f},{1,.563f,.276f},0);
    }
    auto badge=pocket.shift({0,-.013f,.139f});
    draw(orb,badge.scale(.119f,.119f,.027f),cream,7);
    draw(ring,badge.scale(.115f,.115f,.067f),{.97f,.57f,.228f},5);
    for(float side:{-1.f,1.f}){
        auto boot=root.shift({side*.521f,-1.168f+.014f*sin(t*2.5f+side),.54f}).rz(-side*.33f+.030f*twist);
        draw(foot,boot.scale(.309f,.357f,.351f),fur,2);
        V pad{.293f,.199f,.202f};
        draw(orb,boot.shift({0,-.067f,.328f}).scale(.135f,.102f,.038f),pad,2);
        for(int toe=-1;toe<=1;toe++)
            draw(orb,boot.shift({.113f*toe,.102f-.039f*abs(toe),.316f}).rz(-toe*.3f).scale(.045f,.059f,.028f),pad,2);
    }

    draw(sleeve,head.shift({0,-.19f,-.187f}).scale(.969f,.734f,.668f),red);
    draw(face,head.shift({0,-.013f,.04f}).scale(.906f,.767f,.705f),fur,2);
    draw(hood,head,red,1,snug);
    float blinking=max(pet,blinkNow);
    for(float side:{-1.f,1.f}){
      float blink=max(blinking,side>0?wink:0.f);
      if(blink>.84f){
        for(int j=-4;j<=4;j++){
            bead(head,{side*(.244f-.093f*snug)+j*.042f,-.075f-.042f*snug+.0027f*j*j,.774f},
                {.033f,.014f,.025f},{.875f,.72f,.65f},0);
        }
      }else{
      Frame eye=head.shift({side*(.244f-.093f*snug),-.044f-.042f*snug,.76f})
        .rz(side*(-.235f*error+.116f*victory)).ry(side*.163f).scale(1-.372f*snug,(1-.452f*snug-.25f*victory+.07f*touch)*(1-.946f*blink),1-.251f*snug);
      draw(orb,eye.shift({0,0,-.051f}).scale(.228f,.255f,.16f),{.054f,.032f,.037f},0);
      draw(orb,eye.scale(.218f,.249f,.183f),{1,.932f,.815f},0);
      Frame iris=eye.ry(eyeX*.32f-side*.25f).rx(-.055f-eyeY*.279f).shift({0,0,.165f});
      draw(orb,iris.scale(.128f,.146f,.053f),{.063f,.045f,.059f},3);
      bead(iris,{-.032f,.05f,.046f},{.034f,.034f,.012f},{1,.994f,.95f},4);
      bead(iris,{.038f,.006f,.049f},{.014f,.014f,.006f},{.84f,.81f,.82f},4);
      }
      // Both ends of the arm are constrained. The eyelet follows the same morph as the fabric.
      auto vertex=hoodPoint(side*.161f,.293f);
      V pos=vertex.p+vertex.delta*snug;
      Frame socket=head.shift(pos).rx(.19f);
      V gold{.975f,.647f,.285f};
      bead(socket,{0,0,.005f},{.079f,.078f,.025f},{.57f,.102f,.024f});
      draw(ring,socket.shift({0,0,.024f}).scale(.052f,.052f,.058f),gold,5);
      bead(socket,{0,0,.026f},{.044f,.044f,.007f},{.107f,.037f,.024f},0);
      V start=collar.at(pos+V{0,0,.03f});
      float hi=side>0?wave:0;
      float tug=sat(.96f*pull*(1.f-.81f*max(0.f,-side*sidePull))+.77f*busy+.32f*linked);
      float gripX=.294f+.578f*tug+.031f*twist;
      V grip{side*gripX,-.446f+.149f*tug-.16f*pull*max(0.f,side*sidePull)+.028f*breath+.022f*sin(t*2.49f+side*1.86f),1.055f-.065f*tug};
      V paw=mix(grip,V{side*(1.106f+.104f*sin(t*7.6f)),.35f+.053f*breath,.702f},hi);
      V elbow={side*(.76f+.182f*tug+.09f*hi),-.48f+.215f*hi,.43f};
      V axis=(elbow-paw).unit();
      V across=axis.cross({0,1,0}).unit();
      V cut=paw+axis*.204f;
      Frame wrist{chest.rot(across),chest.rot(axis),chest.rot(across.cross(axis)),chest.at(cut)};
      float length=(elbow-cut).len();
      draw(sleeve,chest.shift({side*.657f,-.371f,.261f}).scale(.303f,.301f,.307f),red);
      draw(sleeve,wrist.shift({0,length*.55f,0}).scale(.301f,.251f+.51f*length,.308f),red);
      draw(cuff,wrist.scale(.235f,.093f,.236f),darkred);
      draw(ring,wrist.shift({0,-.088f,0}).rx(pi*.5f).scale(.202f,.202f,.088f),red);
      // The unheld cord drops while the right paw waves.
      V bend=grip+V{0,0,.032f};
      bend=mix(bend,V{start.x+side*.065f,-.411f,1.025f},hi);
      V end=bend+V{side*(.022f-.062f*tug)+.046f*sin(3.1f*t+side*.7f)+.124f*hi,
          -.415f+.108f*tug+.023f*twist,.133f};
      rope(chest,start,start+V{side*.03f,-.088f,.112f},bend+V{-side*.082f,.11f,.0f},bend);
      rope(chest,bend,bend+V{side*.042f,-.112f,.013f},end+V{-.026f*twist,.13f,.019f},end);
      Frame fist=chest.shift(paw).rz(side*(.24f+.52f*hi));
      draw(mitten,fist.shift({side*.053f,.005f,-.051f}).scale(.171f,.175f,.161f),fur,2);
      draw(mitten,fist.shift({-side*.064f,.041f,.088f}).rz(side*.54f).scale(.077f,.09f,.074f),fur,2);
      for(int finger=0;finger<3;finger++){
        float y=.066f-.061f*finger;
        draw(mitten,fist.shift({side*(.039f+abs(y)*.20f),y-.023f,.108f}).rz(side*.065f)
            .scale(.085f,.052f,.054f),fur,2);
      }
      if(side>0 && victory>.05f){
          for(float digit:{-1.f,1.f})
              draw(mitten,chest.shift(paw).shift({digit*.082f,.163f*victory,.05f})
                  .rz(-digit*.33f).scale(.048f,.166f*victory,.062f),fur,2);
      }
      Frame knot=chest.shift(end).rz(.126f*twist+side*.097f);
      bead(knot,{0,-.014f,0},{.057f,.055f,.057f},cream,0);
      for(float angle:{-.32f,.32f})draw(ring,knot.rz(angle).rx(pi*.5f).scale(.054f,.054f,.085f),cream,0);
      draw(tassel,knot.shift({0,-.105f,0}).scale(.061f,.063f,.064f),cream,0);
    }
    mode(bg);glBindVertexArray(0);
    glUniform3f(glGetUniformLocation(bg,"emotion"),busy,error,victory);
    glUniform1f(glGetUniformLocation(bg,"clockTime"),skyTime<0?t:skyTime);glUniform1f(glGetUniformLocation(bg,"fx"),fx);
    glUniform3f(glGetUniformLocation(bg,"base"),base.x,base.y,base.z);
    glUniform1f(glGetUniformLocation(bg,"jump"),touch);glDrawArrays(GL_TRIANGLES,0,3);
 }
};
}
#ifdef __ANDROID__
extern "C" JNIEXPORT jlong JNICALL Java_io_woomi_vpn_Theatre_initScene(JNIEnv* env,jobject,jobject manager){
 return reinterpret_cast<jlong>(new Studio(manager?AAssetManager_fromJava(env,manager):nullptr));
}
extern "C" JNIEXPORT void JNICALL Java_io_woomi_vpn_Theatre_destroyScene(JNIEnv*,jobject,jlong id){ delete reinterpret_cast<Studio*>(id); }
extern "C" JNIEXPORT void JNICALL Java_io_woomi_vpn_Theatre_frame(JNIEnv* env,jobject,jlong id,jint w,jint h,jfloatArray args){
 float a[22];env->GetFloatArrayRegion(args,0,22,a);
 reinterpret_cast<Studio*>(id)->render(w,h,a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8],a[9],{a[10],a[11],a[12]},a[13],a[14],a[15],a[16],a[17],a[18],a[19],a[20],a[21]);
}
#endif

Vertex hoodPoint(float u,float v){
    // Parametric cross sections from the inner lining to the rear pole.
    const V keys[]={{.81,.60,.25},{.82,.64,.48},{.865,.71,.72},{.94,.79,.868},{1.025,.87,.89},{1.08,.94,.822},{1.137,1,.65},{1.125,1,.515},{1.132,1,.35},{1.116,.97,.20},{1.047,.89,-.11},{.88,.75,-.428},{.55,.454,-.635},{.001,.001,-.73}};
    V r=curve(keys,v);
    float x=sin(u),y=-cos(u),k=sat((.68f-v)*2.1f);
    float flute=.009f*sin(8*u+5*v)+.006f*cos(15*u-2*v);
    float seam=exp(-sq(x*64))*sat(y*12)*.41f;
    float peak=sq(sq(max(0.f,y)));
    float pinch=exp(-sq(x*4.6f))*max(-y,0.f);
    V p={r.x*x*(1-.146f*y-.103f*max(y,0.f)+flute)-.082f*peak*(1-k*.42f)*r.y,
      .13f+y*r.y*(.934f+.139f*y+flute)+.123f*peak*r.y-.14f*k-.067f*pinch*k,
      r.z-.224f*x*x*k+.019f*cos(6*u+v*5)*r.y-.014f*seam};
    p.y-=.254f*max(y,0.f)*k;
    // Rolled edge, recessed channels and a seam sewn through the outer layer.
    float fold=exp(-sq((v-.282f)*21.f));
    float rim=exp(-sq((v-.365f)*39.f));
    float thread=exp(-sq((v-.346f)*41.f))*(.5f+.5f*cos(u*70));
    p.z+=.067f*fold-.029f*rim;
    float foldLine=sin(13*u+v*10+3*sin(2*u));
    float gathers=(.52f+.48f*foldLine)*(.52f+.48f*foldLine)*(.5f-.5f*y);
    p.z-=.051f*gathers*r.y;
    p.x+=.035f*x*gathers;
    p.y+=.023f*y*fold;
    float shade=sat((v-.072f)*6.36f);
    float ao=(.29f+.73f*shade)*(.96f+.041f*cos(v*31.f))*(1-.22f*seam);
    ao*=1.f+.084f*fold-.24f*rim+.12f*thread-.18f*gathers;
    // A low, soft brim travels in front of the eyes. Keep crown and eye spacing stable.
    float brim=pow(max(0.f,y),1.45f)*k;
    float tuck=k*(.5f-.5f*y);
    V delta={-.235f*p.x*k+.016f*x*tuck*foldLine,
       -.406f*brim-.057f*y*k+.012f*k*foldLine,
       .064f*k+.187f*brim+.024f*tuck*cos(16*u)};
    return Vertex{p,{},ao,delta};
}
struct Studio{
 Mesh hood,body,face,foot,sleeve,cuff,orb,tassel,plain,cord,ring,mitten;
 GLint lid,span,shut,path;int quality=2;
 GLuint obj,bg;GLint tr,dye,closing;
 Studio(void* manager=nullptr){
  yarnMap();
  obj=program(vert,frag);bg=program(flat,sky);
  tr=glGetUniformLocation(obj,"tr");dye=glGetUniformLocation(obj,"dye");closing=glGetUniformLocation(obj,"morph");
  lid=glGetUniformLocation(obj,"lid");span=glGetUniformLocation(obj,"span");shut=glGetUniformLocation(obj,"shut");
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
  },11500,.072f);
  foot.surface(38,23,ball,4100,.092f);
  hood.surface(108,60,hoodPoint,32500,.041f,true);
  body.surface(88,62,[](float u,float v){
    const V keys[]={{.01,-1.33,1},{.51,-1.31,.86},{.75,-1.25,1},{.77,-1.13,.91},{.90,-1.063,1},{.91,-.966,1},{.86,-.90,.89},{.897,-.83,1},{.88,-.73,1},{.842,-.665,.93},{.852,-.52,1},{.782,-.321,1},{.804,-.224,.85},{.83,-.105,1},{.697,.002,.82},{.002,.08,1}};
    V r=curve(keys,v);
    float x=sin(u),z=cos(u);
    float rib=v<.21f?.011f*cos(83*u):.0f;
    float rad=r.x*(1+rib+.016f*cos(7*u+6*v));
    float wave=.025f*sin(u*3+v*5)+.013f*sin(6*u+v*13);
    return Vertex{{x*rad,r.y+wave,z*rad*.858f},{},r.z*(.97f-.35f*sat(2.4f*(r.y+.58f)))+rib*5,{}};
  },9400,.046f);
  sleeve.surface(48,28,[](float u,float v){
    auto a=ball(u,v);
    float rib=.091f*exp(-sq((a.p.y+.335f+.12f*a.p.x)*10))+.058f*exp(-sq((a.p.y-.06f-.12f*a.p.z)*11));
    a.p.y+=.035f*cos(6*u)*sin(pi*v);
    a.p.x*=1-rib;a.p.z*=1-rib;a.tone=.93f-rib*2;
    return a;
  },3100,.073f);
  cuff.surface(96,10,[](float u,float v){
    float rad=.88f+.10f*sin(pi*v)+.017f*cos(28*u);
    return Vertex{{rad*sin(u),v*2-1,rad*cos(u)},{},.935f+.054f*cos(28*u),{}};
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
 void render(int w,int h,float t,float yaw,float tilt,float eyeX,float eyeY,float touch,float pull,float linked,float busy,float wave,V base,float fx=2,float sidePull=0,float pet=0,float blinkNow=0,float sway=0,float bow=0,float victory=0,float error=0,float skyTime=-1,float parallax=0,float wristTurn=0,float motion=1){
    glViewport(0,0,w,h);glEnable(GL_DEPTH_TEST);glDepthFunc(GL_LEQUAL);
    glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
    float unit=min(w/3.69f,h/3.95f);
    float jump=touch*.082f-.065f;
    auto mode=[&](GLuint p){
        glUseProgram(p);glUniform2f(glGetUniformLocation(p,"view"),unit*2.f/w,unit*2.f/h);
        glUniform1f(glGetUniformLocation(p,"mood"),linked);
    };
    quality=max(0,int(fx));
    if(fx>=0){
    mode(obj);
    float breath=sin(t*2.55f)*motion,twist=sin(t*2.11f)*motion;
    float snug=sat(pull);
    Frame root=Frame{}.shift({.071f*sway,jump,0}).ry(yaw-.094f*sway).rz(-sin(yaw)*.034f+.094f*sway);
    Frame chest=root.shift({0,-1.29f,0}).scale(1,1+breath*.026f+touch*.012f,1).shift({0,1.29f,0});
    auto alignHead=[&](Frame base){return base.shift({0,.472f,.015f}).rz(tilt*.78f+.021f*twist+.019f*busy+.056f*sway+.024f*pet*eyeX)
        .ry(.103f*eyeX+.059f*busy*twist).rx(eyeY*-.078f+.038f*snug+.21f*bow-.09f*touch);};
    Frame head=alignHead(chest), collar=alignHead(Frame{});
    draw(body,chest,red);
    // Folded fleece pocket with a woven tab and two rows of topstitching.
    Frame pocket=chest.shift({0,-.796f,.683f});
    draw(orb,pocket.scale(.495f,.241f,.129f),{.94f,.24f,.052f});
    draw(orb,pocket.shift({0,.019f,.007f}).scale(.493f,.224f,.132f),red);
    for(int i=-4;i<=4;i++) {
        float x=.071f*i;
        bead(pocket,{x,-.154f+.235f*x*x,.098f-.09f*x*x},{.022f,.005f,.006f},{1,.563f,.276f},0);
    }
    auto badge=pocket.shift({0,-.013f,.144f});
    draw(orb,badge.scale(.135f,.135f,.030f),cream,7);
    draw(ring,badge.scale(.129f,.129f,.061f),{.97f,.57f,.228f},5);
    for(float side:{-1.f,1.f}){
        auto boot=root.shift({side*.498f,-1.168f+.014f*sin(t*2.5f+side)+.062f*max(0.f,side*sway),.54f}).rz(-side*.33f+.030f*twist);
        draw(foot,boot.scale(.337f,.378f,.351f),fur,2);
        V pad{.435f,.297f,.272f};
        draw(orb,boot.shift({0,-.055f,.341f}).scale(.146f,.112f,.036f),pad,2);
        for(int toe=-1;toe<=1;toe++)
            draw(orb,boot.shift({.113f*toe,.102f-.039f*abs(toe),.338f}).rz(-toe*.3f).scale(.045f,.059f,.028f),pad,2);
    }

    draw(sleeve,head.shift({0,-.19f,-.187f}).scale(.969f,.734f,.668f),red);
    draw(face,head.shift({0,-.002f,.04f}).scale(.906f,.767f,.705f),fur,2);
    draw(hood,head,red,1,snug);
    float joy=sat((victory-.13f)*1.47f);
    float blinking=max(max(pet,blinkNow),joy);
    for(float side:{-1.f,1.f}){
      float blink=blinking;
      Frame eye=head.shift({side*.229f,-.034f-.010f*snug,.767f})
          .rz(side*(-.16f*error+.036f*victory));
      // Eyelids occlude the solid eye, iris and catchlights together.
      if(blink<.999f){
          V up=eye.y.unit(), hor=eye.x.unit();
          glUniform4f(lid,up.x,up.y,up.z,-(up.x*eye.p.x+up.y*eye.p.y+up.z*eye.p.z));
          glUniform4f(span,hor.x,hor.y,hor.z,-(hor.x*eye.p.x+hor.y*eye.p.y+hor.z*eye.p.z));
          glUniform1f(shut,blink);
          draw(orb,eye.shift({0,0,-.041f}).scale(.224f,.241f,.159f),{.052f,.028f,.035f},0);
          draw(orb,eye.scale(.209f,.232f,.181f),{1,.913f,.816f},0);
          Frame iris=eye.ry(eyeX*.46f-side*.124f+.092f).rx(-.053f-eyeY*.39f).shift({0,0,.158f});
          draw(orb,iris.scale(.135f,.151f,.052f),{.045f,.024f,.034f},3);
          bead(iris,{-.041f,.055f,.047f},{.030f,.030f,.012f},{1,.994f,.98f},4);
          bead(iris,{.043f,.007f,.049f},{.011f,.011f,.006f},{.84f,.81f,.82f},4);
          glUniform1f(shut,0);
      }
      if(blink>.70f){
          float k=sat((blink-.70f)/.28f);
          // Tapered, upturned smiles in place of the open eyes.
          float happy=sat(joy*1.2f);
          for(int i=-8;i<8;i++){
              auto arc=[&](int n){
                  float u=n*.125f;
                  return V{u*.174f, (.044f*u*u-.027f)*(1-happy)+(.046f-.134f*u*u)*happy,.063f};
              };
              V a=arc(i),b=arc(i+1);
              float radius=k*(.014f+.026f*happy)*(1-.68f*sq((i+.5f)/8.f));
              draw(plain,eye.tube(a+(a-b)*.42f,b+(b-a)*.42f,radius),mix({.49f,.337f,.306f},{1,.901f,.71f},happy),4);
          }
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
      // Each shoulder, elbow and paw lives in chest space. The paw releases the
      // cord before rotating forward. Only arm and hand transforms use wave.
      float hi=sat(max(side>0?wave:0.f,victory));
      float tug=snug*(.60f+.40f*busy)+.19f*sin(pi*snug);
      float gripX=.292f+.228f*tug+.016f*twist;
      V grip{side*gripX,-.448f-.064f*tug+.023f*breath+.018f*sin(t*2.49f+side*1.86f)*motion,1.047f-.065f*tug};
      V shoulder{side*.619f,-.335f,.302f};
      V rest={side*(.758f+.132f*tug),-.482f+.026f*breath,.504f};
      V elbow=mix(rest,V{side*(.842f+.047f*victory),-.293f+.113f*victory,.591f},hi);
      V raised{side*(1.008f+.30f*wristTurn+.082f*victory),.172f+.034f*breath+.19f*victory+.079f*side*sway,1.062f};
      V palmDir=mix((grip-rest).unit(),(raised-elbow).unit(),hi);
      palmDir.z+=.19f*sin(pi*hi);
      float reach=(grip-rest).len()*(1-hi)+(raised-elbow).len()*hi;
      V paw=elbow+palmDir.unit()*reach;
      V axis=(elbow-paw).unit();
      V across=axis.cross({0,1,0}).unit();
      V cut=paw+axis*.220f;
      Frame wrist{chest.rot(across),chest.rot(axis),chest.rot(across.cross(axis)),chest.at(cut)};
      float length=(elbow-cut).len();
      draw(sleeve,chest.shift((shoulder+elbow)*.5f).scale(.307f,.300f,.315f),red);
      draw(sleeve,wrist.shift({0,length*.55f,0}).scale(.269f,.228f+.55f*length,.274f),red);
      draw(orb,wrist.shift({0,-.039f,0}).scale(.213f,.09f,.214f),darkred);
      draw(cuff,wrist.scale(.239f,.083f,.242f),darkred);
      draw(ring,wrist.shift({0,-.072f,0}).rx(pi*.5f).scale(.199f,.201f,.09f),red);
      // Cord control points are independent of the wrist rotation while free.
      float loose=sat(hi*2.6f);
      V bend=mix(grip+V{0,0,.032f},V{start.x+side*.116f,-.452f,.968f},loose);
      V end=bend+V{side*.016f+.027f*sin(2.61f*t+side*.7f)*motion+.039f*loose-.075f*sway,
          -.417f+.034f*tug+.011f*twist,.102f};
      rope(chest,start,start+V{side*.03f,-.088f,.112f},bend+V{-side*.046f,.108f,.0f},bend);
      rope(chest,bend,bend+V{side*.042f,-.112f,.013f},end+V{-.026f*twist,.13f,.019f},end);
      Frame fist=chest.shift(paw).rz(side*(.076f-.36f*hi+wristTurn*hi)).ry(side*(.32f*(1-hi)));
      draw(mitten,fist.scale(.169f,.163f,.136f),fur,2);
      auto thumb=fist.shift({-side*(.092f+.049f*hi),.038f+.027f*hi,.077f-.059f*hi});
      draw(mitten,thumb.rz(side*.57f).scale(.067f,.093f,.071f),fur,2);
      for(int finger=-1;finger<=1;finger++){
          float x=(.073f+.017f*hi)*finger;
          float y=.062f+hi*(.092f-.028f*abs(finger));
          Frame digit=fist.shift({x,y,.076f-.07f*hi}).rz(-finger*(.088f+.215f*hi)).rx(.8f*(1-hi));
          draw(mitten,digit.scale(.063f,.083f+.024f*hi,.060f),fur,2);
      }
      Frame knot=chest.shift(end).rz(.126f*twist+side*.097f);
      bead(knot,{0,-.014f,0},{.057f,.055f,.057f},cream,0);
      for(float angle:{-.32f,.32f})draw(ring,knot.rz(angle).rx(pi*.5f).scale(.054f,.054f,.085f),cream,0);
      draw(tassel,knot.shift({0,-.105f,0}).scale(.061f,.063f,.064f),cream,0);
    }
    }
    mode(bg);glBindVertexArray(0);
    glUniform1f(glGetUniformLocation(bg,"parallax"),parallax);
    glUniform3f(glGetUniformLocation(bg,"emotion"),busy,error,victory);
    glUniform1f(glGetUniformLocation(bg,"clockTime"),skyTime<0?t:skyTime);glUniform1f(glGetUniformLocation(bg,"fx"),fx);
    glUniform3f(glGetUniformLocation(bg,"base"),base.x,base.y,base.z);
    glUniform1f(glGetUniformLocation(bg,"jump"),touch);glDrawArrays(GL_TRIANGLES,0,3);
 }
};
}
#ifdef __ANDROID__
extern "C" JNIEXPORT jlong JNICALL Java_io_woomi_vpn_Theatre_initScene(JNIEnv*,jobject){
 return reinterpret_cast<jlong>(new Studio());
}
extern "C" JNIEXPORT void JNICALL Java_io_woomi_vpn_Theatre_destroyScene(JNIEnv*,jobject,jlong id){
 delete reinterpret_cast<Studio*>(id);
}
extern "C" JNIEXPORT void JNICALL Java_io_woomi_vpn_Theatre_frame(JNIEnv* env,jobject,jlong id,jint w,jint h,jfloatArray args){
 float a[25];env->GetFloatArrayRegion(args,0,25,a);
 reinterpret_cast<Studio*>(id)->render(w,h,a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8],a[9],{a[10],a[11],a[12]},a[13],0,a[15],a[16],a[17],a[18],a[19],a[20],a[21],a[24],a[23],a[22]);
}
#endif

// Offline, tileable micro-height atlas. No runtime baking on the phone.
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <vector>
using namespace std;
int main(){
    constexpr int N=4096;
    constexpr float tau=6.28318530718f;
    vector<unsigned char> h(N*N);
    unsigned seed=25071;
    auto sample=[&](){seed=1664525u*seed+1013904223u;return (seed>>8)/16777216.f;};
    auto byte=[](float x){return (unsigned char)clamp(x,0.f,255.f);};
    for(int y=0;y<N;y++)for(int x=0;x<N;x++){
        float u=tau*x/N,v=tau*y/N;
        float loop=u*48+.25f*sin(3*v+u*5)+.11f*sin(15*v-9*u);
        float rise=v*68+2.65f*sqrt(.04f+.96f*powf(sin(loop*.5f),2))+.19f*sin(u*4-v*9);
        float thread=cos(rise)*28+12*cos(3*rise+.45f*sin(loop))+10*cos(2*loop);
        float fluff=12*sin(4*u+11*v+sin(17*u+v))+9*cos(16*u-13*v+cos(11*u));
        h[y*N+x]=byte(123+thread+fluff+46*(sample()-.5f));
    }
    // Strands combed downhill in loose clumps, with bent tips.
    for(int i=0;i<440000;i++){
        float x=sample()*N,y=sample()*N;
        float slope=.46f*sin(18*tau*x/N+sin(5*tau*y/N))+.9f*(sample()-.5f);
        float curve=.55f*(sample()-.5f),glint=105*(sample()-.43f);
        int len=8+int(sample()*38);
        for(int j=0;j<len;j++){
            int cell=(int(y+j)&4095)*N+(int(x+j*(slope+curve*j/len))&4095);
            h[cell]=byte(h[cell]+glint*sin(tau*.5f*j/len));
        }
    }
    return fwrite(h.data(),1,h.size(),stdout)!=h.size();
}

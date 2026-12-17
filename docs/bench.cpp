// Host-only renderer comparison. Reuse this file with -I pointing at either version of studio.
#include <GLES3/gl3.h>
#include <EGL/egl.h>
#include <chrono>
#include <cstdio>

static int draws, vertices;
static void counted(GLenum kind, GLint first, GLsizei count) {
    ++draws;
    vertices += count;
    glDrawArrays(kind, first, count);
}
#define glDrawArrays counted
#include "stage.cpp"
#undef glDrawArrays

int main() {
    EGLDisplay display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (!eglInitialize(display, nullptr, nullptr)) return 1;
    const int attributes[] = {
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_DEPTH_SIZE, 24, EGL_NONE
    };
    EGLConfig cfg;
    int count;
    if (!eglChooseConfig(display, attributes, &cfg, 1, &count) || !count) return 2;
    constexpr int width=480, height=544;
    const int dims[]={EGL_WIDTH,width,EGL_HEIGHT,height,EGL_NONE};
    const int version[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
    auto surface=eglCreatePbufferSurface(display,cfg,dims);
    auto context=eglCreateContext(display,cfg,EGL_NO_CONTEXT,version);
    if (!eglMakeCurrent(display,surface,surface,context)) return 3;
    Studio studio;
    for(int active=0;active<2;active++) {
        std::vector<double> times;
        for(int i=-8;i<55;i++){
            draws=vertices=0;
            float t=1.5f+i/60.f;
            const auto start=std::chrono::steady_clock::now();
            studio.render(width,height,t,.86f*exp(-4.f*(t-1.5f))-.075f,-.044f,.2f,.15f,0,0,
                          float(active),0,0,{.067f,.059f,.126f});
            glFinish();
            if(i>=0)times.push_back(std::chrono::duration<double,std::milli>(
                std::chrono::steady_clock::now()-start).count());
            if(glGetError()!=GL_NO_ERROR) return 4;
        }
        std::sort(times.begin(),times.end());
        printf("online=%d draws=%d triangles=%d median=%.2fms p95=%.2fms\n",
               active,draws,vertices/3,times[27],times[52]);
    }
    eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
    eglDestroySurface(display,surface);
    eglDestroyContext(display,context);
    eglTerminate(display);
}

#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include "nativeapi.h"

static JavaVM *vm;
static jobject service;
static jmethodID protect;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *v,void *unused){vm=v;return JNI_VERSION_1_6;}

int guard_socket(int fd) {
    JNIEnv *env;
    int detach=(*vm)->GetEnv(vm,(void**)&env,JNI_VERSION_1_6)!=JNI_OK;
    if(detach && (*vm)->AttachCurrentThread(vm,&env,NULL)!=JNI_OK) return 0;
    pthread_mutex_lock(&lock);
    int ok=service && (*env)->CallBooleanMethod(env,service,protect,(jint)fd);
    if((*env)->ExceptionCheck(env)){ (*env)->ExceptionClear(env); ok=0; }
    pthread_mutex_unlock(&lock);
    if(detach) (*vm)->DetachCurrentThread(vm);
    return ok;
}
JNIEXPORT void JNICALL Java_io_woomi_vpn_Relay_bind(JNIEnv *env,jobject o,jobject s) {
    pthread_mutex_lock(&lock);
    if(service) (*env)->DeleteGlobalRef(env,service);
    service=s ? (*env)->NewGlobalRef(env,s) : NULL;
    if(s) protect=(*env)->GetMethodID(env,(*env)->GetObjectClass(env,s),"protect","(I)Z");
    pthread_mutex_unlock(&lock);
}
JNIEXPORT jint JNICALL Java_io_woomi_vpn_Relay_start(JNIEnv*e,jobject o,jint fd,jstring info) {
    const char* data=(*e)->GetStringUTFChars(e,info,NULL);
    if(!data) return -1;
    int res=OpenRelay(fd,(char*)data);
    (*e)->ReleaseStringUTFChars(e,info,data);
    return res;
}
JNIEXPORT void JNICALL Java_io_woomi_vpn_Relay_stop(JNIEnv*e,jobject o){CloseRelay();}
JNIEXPORT jlong JNICALL Java_io_woomi_vpn_Relay_bytes(JNIEnv*e,jobject o,jboolean incoming){return CountBytes(incoming);}

#pragma once
#include <jni.h>
#include <stdint.h>
typedef struct ANativeWindow ANativeWindow;
typedef struct { int32_t width,height,stride,format; void*bits; uint32_t r[6]; } ANativeWindow_Buffer;
#define WINDOW_FORMAT_RGBX_8888 2
static ANativeWindow*ANativeWindow_fromSurface(JNIEnv*e,jobject o){return 0;}
static void ANativeWindow_release(ANativeWindow*w){}
static int ANativeWindow_setBuffersGeometry(ANativeWindow*w,int a,int b,int c){return -1;}
static int ANativeWindow_lock(ANativeWindow*w,ANativeWindow_Buffer*b,void*d){return -1;}
static int ANativeWindow_unlockAndPost(ANativeWindow*w){return -1;}

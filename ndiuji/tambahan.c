#include "ndi_jni.c"
/* uji: ambil piksel RGBX di x,y dari gambar yang dipegang */
JNIEXPORT jint JNICALL Java_com_yuklive_app_video_ndi_Ndi_pixel(JNIEnv*e,jclass c,jlong h,jint x,jint y){
  session*s=(session*)(intptr_t)h; if(s->type!=FRAME_VIDEO) return -1;
  uint8_t*p=s->video.data+(size_t)y*s->video.stride+x*4; return p[0]<<16|p[1]<<8|p[2]; }

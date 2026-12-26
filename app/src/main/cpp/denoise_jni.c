#include <jni.h>
#include <stdint.h>
#include "rnnoise.h"

#define FRAME 480

JNIEXPORT jlong JNICALL Java_com_yuklive_app_audio_RnNoise_open(JNIEnv *env, jobject self) {
    return (jlong) (intptr_t) rnnoise_create(NULL);
}

JNIEXPORT void JNICALL Java_com_yuklive_app_audio_RnNoise_close(JNIEnv *env, jobject self, jlong handle) {
    if (handle) rnnoise_destroy((DenoiseState *) (intptr_t) handle);
}

/* Meredam 480 sampel mono 48 kHz (10 ms) di tempat. Hasil: peluang ada suara orang, 0..1. */
JNIEXPORT jfloat JNICALL Java_com_yuklive_app_audio_RnNoise_process(JNIEnv *env, jobject self, jlong handle, jfloatArray data) {
    float buf[FRAME];
    if (!handle || (*env)->GetArrayLength(env, data) < FRAME) return 0.f;
    (*env)->GetFloatArrayRegion(env, data, 0, FRAME, buf);
    float voice = rnnoise_process_frame((DenoiseState *) (intptr_t) handle, buf, buf);
    (*env)->SetFloatArrayRegion(env, data, 0, FRAME, buf);
    return voice;
}

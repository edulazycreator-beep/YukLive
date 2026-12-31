/*
 * Jembatan ke pustaka NDI (libndi.so). Fungsinya dipanggil langsung lewat dlsym, tanpa libdevolay-natives:
 * versi Android pustaka itu tidak membawa pustaka standar C++-nya sendiri, jadi selalu gagal dimuat di HP.
 *
 * Bentuk struct mengikuti antarmuka C NDI SDK 5 (ABI-nya tetap sama sejak v3).
 */
#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

typedef struct { const char *name; const char *url; } ndi_source;
typedef struct { bool show_local; const char *groups; const char *extra_ips; } ndi_find_create;
typedef struct { ndi_source source; int color_format; int bandwidth; bool allow_fields; const char *name; } ndi_recv_create;
typedef struct {
    int width, height, fourcc, rate_n, rate_d;
    float aspect;
    int format;
    int64_t timecode;
    uint8_t *data;
    int stride;
    const char *metadata;
    int64_t timestamp;
} ndi_video;
typedef struct {
    int rate, channels, samples;
    int64_t timecode;
    float *data;
    int channel_stride;
    const char *metadata;
    int64_t timestamp;
} ndi_audio;

typedef struct { const char *name; const char *groups; bool clock_video, clock_audio; } ndi_send_create;
typedef struct { bool on_program, on_preview; } ndi_tally;

#define FOURCC_NV12 ('N' | ('V' << 8) | ('1' << 16) | ('2' << 24))
#define TIMECODE_NOW INT64_MAX

enum { FRAME_NONE = 0, FRAME_VIDEO = 1, FRAME_AUDIO = 2, FRAME_ERROR = 4 };
enum { COLOR_RGBX_RGBA = 2, BANDWIDTH_LOW = 0, BANDWIDTH_HIGH = 100 };

static struct {
    bool ready;
    bool (*initialize)(void);
    const char *(*version)(void);
    void *(*find_create)(const ndi_find_create *);
    void (*find_destroy)(void *);
    const ndi_source *(*find_sources)(void *, uint32_t *);
    void *(*recv_create)(const ndi_recv_create *);
    void (*recv_destroy)(void *);
    int (*recv_capture)(void *, ndi_video *, ndi_audio *, void *, uint32_t);
    void (*free_video)(void *, const ndi_video *);
    void (*free_audio)(void *, const ndi_audio *);
    int (*connections)(void *);
    void *(*send_create)(const ndi_send_create *);
    void (*send_destroy)(void *);
    void (*send_video)(void *, const ndi_video *);
    void (*send_audio)(void *, const ndi_audio *);
    int (*send_connections)(void *, uint32_t);
    bool (*send_tally)(void *, ndi_tally *, uint32_t);
} ndi;

/* Satu penerima beserta gambar / suara yang sedang dipegang. */
typedef struct {
    void *recv;
    int type;
    ndi_video video;
    ndi_audio audio;
} session;

/* Teks dari Kotlin: UTF-8 diakhiri nol. Hasilnya dibebaskan pemanggil. */
static char *text(JNIEnv *env, jbyteArray bytes) {
    if (bytes == NULL) return NULL;
    jsize n = (*env)->GetArrayLength(env, bytes);
    if (n == 0) return NULL;
    char *out = malloc((size_t) n + 1);
    if (out == NULL) return NULL;
    (*env)->GetByteArrayRegion(env, bytes, 0, n, (jbyte *) out);
    out[n] = 0;
    return out;
}

/* @return pesan kesalahan, atau null kalau berhasil. */
JNIEXPORT jstring JNICALL Java_com_yuklive_app_video_ndi_Ndi_load(JNIEnv *env, jclass clazz) {
    if (ndi.ready) return NULL;
    void *lib = dlopen("libndi.so", RTLD_NOW | RTLD_LOCAL);
    if (lib == NULL) {
        const char *why = dlerror();
        return (*env)->NewStringUTF(env, why != NULL ? why : "dlopen libndi.so");
    }
#define LOAD(field, symbol) \
    *(void **) (&ndi.field) = dlsym(lib, symbol); \
    if (ndi.field == NULL) return (*env)->NewStringUTF(env, "libndi.so: " symbol);
    LOAD(initialize, "NDIlib_initialize")
    LOAD(version, "NDIlib_version")
    LOAD(find_create, "NDIlib_find_create_v2")
    LOAD(find_destroy, "NDIlib_find_destroy")
    LOAD(find_sources, "NDIlib_find_get_current_sources")
    LOAD(recv_create, "NDIlib_recv_create_v3")
    LOAD(recv_destroy, "NDIlib_recv_destroy")
    LOAD(recv_capture, "NDIlib_recv_capture_v2")
    LOAD(free_video, "NDIlib_recv_free_video_v2")
    LOAD(free_audio, "NDIlib_recv_free_audio_v2")
    LOAD(connections, "NDIlib_recv_get_no_connections")
    LOAD(send_create, "NDIlib_send_create")
    LOAD(send_destroy, "NDIlib_send_destroy")
    LOAD(send_video, "NDIlib_send_send_video_async_v2")
    LOAD(send_audio, "NDIlib_send_send_audio_v2")
    LOAD(send_connections, "NDIlib_send_get_no_connections")
    LOAD(send_tally, "NDIlib_send_get_tally")
#undef LOAD
    if (!ndi.initialize()) return (*env)->NewStringUTF(env, "NDIlib_initialize");
    ndi.ready = true;
    return NULL;
}

JNIEXPORT jstring JNICALL Java_com_yuklive_app_video_ndi_Ndi_version(JNIEnv *env, jclass clazz) {
    return (*env)->NewStringUTF(env, ndi.ready ? ndi.version() : "");
}

JNIEXPORT jlong JNICALL Java_com_yuklive_app_video_ndi_Ndi_openFinder(JNIEnv *env, jclass clazz, jbyteArray ips) {
    if (!ndi.ready) return 0;
    char *extra = text(env, ips);
    ndi_find_create c = {.show_local = true, .groups = NULL, .extra_ips = extra};
    void *f = ndi.find_create(&c);
    free(extra);
    return (jlong) (intptr_t) f;
}

JNIEXPORT void JNICALL Java_com_yuklive_app_video_ndi_Ndi_closeFinder(JNIEnv *env, jclass clazz, jlong finder) {
    if (finder != 0) ndi.find_destroy((void *) (intptr_t) finder);
}

/* Satu baris per pengirim: nama <tab> alamat. */
JNIEXPORT jbyteArray JNICALL Java_com_yuklive_app_video_ndi_Ndi_sources(JNIEnv *env, jclass clazz, jlong finder) {
    uint32_t n = 0;
    const ndi_source *list = finder != 0 ? ndi.find_sources((void *) (intptr_t) finder, &n) : NULL;
    size_t size = 0;
    for (uint32_t i = 0; list != NULL && i < n; i++) {
        size += (list[i].name ? strlen(list[i].name) : 0) + (list[i].url ? strlen(list[i].url) : 0) + 2;
    }
    char *buf = malloc(size + 1);
    if (buf == NULL) return (*env)->NewByteArray(env, 0);
    size_t at = 0;
    for (uint32_t i = 0; list != NULL && i < n; i++) {
        const char *parts[2] = {list[i].name ? list[i].name : "", list[i].url ? list[i].url : ""};
        for (int p = 0; p < 2; p++) {
            size_t len = strlen(parts[p]);
            memcpy(buf + at, parts[p], len);
            at += len;
            buf[at++] = p == 0 ? '\t' : '\n';
        }
    }
    jbyteArray out = (*env)->NewByteArray(env, (jsize) at);
    if (out != NULL) (*env)->SetByteArrayRegion(env, out, 0, (jsize) at, (const jbyte *) buf);
    free(buf);
    return out;
}

JNIEXPORT jlong JNICALL Java_com_yuklive_app_video_ndi_Ndi_openReceiver(
        JNIEnv *env, jclass clazz, jbyteArray name, jbyteArray url, jboolean low) {
    if (!ndi.ready) return 0;
    char *n = text(env, name);
    char *u = text(env, url);
    ndi_recv_create c = {
            .source = {.name = n, .url = u}, .color_format = COLOR_RGBX_RGBA,
            .bandwidth = low ? BANDWIDTH_LOW : BANDWIDTH_HIGH, .allow_fields = false, .name = "OPhoneLive",
    };
    void *recv = ndi.recv_create(&c);
    free(n);
    free(u);
    if (recv == NULL) return 0;
    session *s = calloc(1, sizeof(session));
    if (s == NULL) {
        ndi.recv_destroy(recv);
        return 0;
    }
    s->recv = recv;
    return (jlong) (intptr_t) s;
}

static void done(session *s) {
    if (s->type == FRAME_VIDEO) ndi.free_video(s->recv, &s->video);
    if (s->type == FRAME_AUDIO) ndi.free_audio(s->recv, &s->audio);
    s->type = FRAME_NONE;
}

JNIEXPORT void JNICALL Java_com_yuklive_app_video_ndi_Ndi_closeReceiver(JNIEnv *env, jclass clazz, jlong handle) {
    session *s = (session *) (intptr_t) handle;
    if (s == NULL) return;
    done(s);
    ndi.recv_destroy(s->recv);
    free(s);
}

/* Ambil kiriman berikutnya; yang sebelumnya dilepas. info = lebar, tinggi, fps n, fps d / rate, kanal, sampel. */
JNIEXPORT jint JNICALL Java_com_yuklive_app_video_ndi_Ndi_next(JNIEnv *env, jclass clazz, jlong handle, jint timeout, jintArray info) {
    session *s = (session *) (intptr_t) handle;
    done(s);
    memset(&s->video, 0, sizeof(s->video));
    memset(&s->audio, 0, sizeof(s->audio));
    s->type = ndi.recv_capture(s->recv, &s->video, &s->audio, NULL, (uint32_t) timeout);
    jint v[4] = {0, 0, 0, 0};
    if (s->type == FRAME_VIDEO) {
        v[0] = s->video.width, v[1] = s->video.height, v[2] = s->video.rate_n, v[3] = s->video.rate_d;
    } else if (s->type == FRAME_AUDIO) {
        v[0] = s->audio.rate, v[1] = s->audio.channels, v[2] = s->audio.samples;
    }
    (*env)->SetIntArrayRegion(env, info, 0, 4, v);
    return s->type;
}

JNIEXPORT jint JNICALL Java_com_yuklive_app_video_ndi_Ndi_connections(JNIEnv *env, jclass clazz, jlong handle) {
    session *s = (session *) (intptr_t) handle;
    return s == NULL ? 0 : ndi.connections(s->recv);
}

/* Salin gambar yang sedang dipegang langsung ke permukaan video (sekali salin, tanpa Bitmap). */
JNIEXPORT jboolean JNICALL Java_com_yuklive_app_video_ndi_Ndi_draw(JNIEnv *env, jclass clazz, jlong handle, jobject surface) {
    session *s = (session *) (intptr_t) handle;
    if (s == NULL || s->type != FRAME_VIDEO || s->video.data == NULL || surface == NULL) return JNI_FALSE;
    const ndi_video *f = &s->video;
    if (f->width <= 0 || f->height <= 0 || f->stride < f->width * 4) return JNI_FALSE;
    ANativeWindow *win = ANativeWindow_fromSurface(env, surface);
    if (win == NULL) return JNI_FALSE;
    bool ok = false;
    ANativeWindow_Buffer b;
    if (ANativeWindow_setBuffersGeometry(win, f->width, f->height, WINDOW_FORMAT_RGBX_8888) == 0 && ANativeWindow_lock(win, &b, NULL) == 0) {
        int rows = f->height < b.height ? f->height : b.height;
        size_t row = (size_t) (f->width < b.width ? f->width : b.width) * 4;
        uint8_t *to = b.bits;
        for (int y = 0; y < rows; y++) memcpy(to + (size_t) y * b.stride * 4, f->data + (size_t) y * f->stride, row);
        ok = ANativeWindow_unlockAndPost(win) == 0;
    }
    ANativeWindow_release(win);
    return ok ? JNI_TRUE : JNI_FALSE;
}

/* Suara yang sedang dipegang (float per kanal) menjadi PCM 16-bit selang-seling, paling banyak 2 kanal. */
JNIEXPORT jint JNICALL Java_com_yuklive_app_video_ndi_Ndi_samples(JNIEnv *env, jclass clazz, jlong handle, jshortArray out) {
    session *s = (session *) (intptr_t) handle;
    if (s == NULL || s->type != FRAME_AUDIO || s->audio.data == NULL) return 0;
    const ndi_audio *a = &s->audio;
    int channels = a->channels > 2 ? 2 : a->channels;
    jsize room = (*env)->GetArrayLength(env, out);
    int n = a->samples;
    if (channels <= 0 || n <= 0) return 0;
    if (n > room / channels) n = room / channels;
    jshort *pcm = (*env)->GetPrimitiveArrayCritical(env, out, NULL);
    if (pcm == NULL) return 0;
    for (int c = 0; c < channels; c++) {
        const float *in = (const float *) ((const uint8_t *) a->data + (size_t) c * a->channel_stride);
        for (int i = 0; i < n; i++) {
            float v = in[i];
            v = v > 1.f ? 1.f : v < -1.f ? -1.f : v;
            pcm[i * channels + c] = (jshort) (v * 32767.f);
        }
    }
    (*env)->ReleasePrimitiveArrayCritical(env, out, pcm, 0);
    return n * channels;
}

/* ---------------------------------------------------------------- Mengirim */

/* Dua gambar bergantian: satu diisi, satu masih dibaca pustaka NDI di latar belakang. */
typedef struct {
    void *send;
    uint8_t *image[2];
    size_t image_size;
    int turn;
    float *sound;
    size_t sound_size;
} sender;

JNIEXPORT jlong JNICALL Java_com_yuklive_app_video_ndi_Ndi_openSender(JNIEnv *env, jclass clazz, jbyteArray name) {
    if (!ndi.ready) return 0;
    char *n = text(env, name);
    /* Iramanya dari kamera dan mikrofon, jadi pustaka NDI tidak perlu menahan. */
    ndi_send_create c = {.name = n != NULL ? n : "OPhoneLive", .groups = NULL, .clock_video = false, .clock_audio = false};
    void *send = ndi.send_create(&c);
    free(n);
    if (send == NULL) return 0;
    sender *s = calloc(1, sizeof(sender));
    if (s == NULL) {
        ndi.send_destroy(send);
        return 0;
    }
    s->send = send;
    return (jlong) (intptr_t) s;
}

JNIEXPORT void JNICALL Java_com_yuklive_app_video_ndi_Ndi_closeSender(JNIEnv *env, jclass clazz, jlong handle) {
    sender *s = (sender *) (intptr_t) handle;
    if (s == NULL) return;
    ndi.send_video(s->send, NULL); /* tunggu gambar terakhir selesai dibaca */
    ndi.send_destroy(s->send);
    free(s->image[0]);
    free(s->image[1]);
    free(s->sound);
    free(s);
}

JNIEXPORT jint JNICALL Java_com_yuklive_app_video_ndi_Ndi_viewers(JNIEnv *env, jclass clazz, jlong handle) {
    sender *s = (sender *) (intptr_t) handle;
    return s == NULL ? 0 : ndi.send_connections(s->send, 0);
}

JNIEXPORT jint JNICALL Java_com_yuklive_app_video_ndi_Ndi_tally(JNIEnv *env, jclass clazz, jlong handle) {
    sender *s = (sender *) (intptr_t) handle;
    if (s == NULL) return 0;
    ndi_tally t = {false, false};
    ndi.send_tally(s->send, &t, 0);
    return t.on_program ? 1 : t.on_preview ? 2 : 0;
}

/* YUV 4:2:0 dari kamera menjadi NV12 rapat, diputar 180 derajat bila perlu, lalu dikirim. */
JNIEXPORT void JNICALL Java_com_yuklive_app_video_ndi_Ndi_sendVideo(
        JNIEnv *env, jclass clazz, jlong handle, jobject jy, jobject ju, jobject jv,
        jint y_stride, jint uv_stride, jint uv_pixel, jint width, jint height, jint fps, jboolean flip) {
    sender *s = (sender *) (intptr_t) handle;
    const uint8_t *y = (*env)->GetDirectBufferAddress(env, jy);
    const uint8_t *u = (*env)->GetDirectBufferAddress(env, ju);
    const uint8_t *v = (*env)->GetDirectBufferAddress(env, jv);
    if (s == NULL || y == NULL || u == NULL || v == NULL || width <= 0 || height <= 0 || width % 2 || height % 2) return;
    size_t w = (size_t) width, h = (size_t) height, size = w * h * 3 / 2;
    if (size != s->image_size) {
        ndi.send_video(s->send, NULL);
        s->image_size = 0;
        for (int i = 0; i < 2; i++) {
            free(s->image[i]);
            s->image[i] = malloc(size);
        }
        if (s->image[0] == NULL || s->image[1] == NULL) return;
        s->image_size = size;
    }
    uint8_t *out = s->image[s->turn];
    for (size_t r = 0; r < h; r++) {
        const uint8_t *in = y + (flip ? h - 1 - r : r) * (size_t) y_stride;
        uint8_t *to = out + r * w;
        if (!flip) memcpy(to, in, w);
        else for (size_t i = 0; i < w; i++) to[i] = in[w - 1 - i];
    }
    uint8_t *uv = out + w * h;
    size_t half = w / 2, rows = h / 2, step = (size_t) uv_pixel;
    bool packed = !flip && step == 2 && v == u + 1;
    for (size_t r = 0; r < rows; r++) {
        size_t from = (flip ? rows - 1 - r : r) * (size_t) uv_stride;
        const uint8_t *iu = u + from, *iv = v + from;
        uint8_t *to = uv + r * w;
        if (packed) memcpy(to, iu, w);
        else for (size_t i = 0; i < half; i++) {
            size_t at = (flip ? half - 1 - i : i) * step;
            to[i * 2] = iu[at];
            to[i * 2 + 1] = iv[at];
        }
    }
    ndi_video f = {
            .width = width, .height = height, .fourcc = FOURCC_NV12, .rate_n = fps * 1000, .rate_d = 1000,
            .aspect = (float) width / (float) height, .format = 1 /* progresif */, .timecode = TIMECODE_NOW,
            .data = out, .stride = width, .metadata = NULL, .timestamp = 0,
    };
    ndi.send_video(s->send, &f);
    s->turn = 1 - s->turn;
}

/* PCM 16-bit selang-seling menjadi float per kanal. */
JNIEXPORT void JNICALL Java_com_yuklive_app_video_ndi_Ndi_sendAudio(
        JNIEnv *env, jclass clazz, jlong handle, jshortArray pcm, jint samples, jint channels, jint rate) {
    sender *s = (sender *) (intptr_t) handle;
    if (s == NULL || samples <= 0 || channels <= 0 || (*env)->GetArrayLength(env, pcm) < samples * channels) return;
    size_t need = (size_t) samples * (size_t) channels;
    if (need > s->sound_size) {
        free(s->sound);
        s->sound = malloc(need * sizeof(float));
        s->sound_size = s->sound != NULL ? need : 0;
        if (s->sound == NULL) return;
    }
    jshort *in = (*env)->GetPrimitiveArrayCritical(env, pcm, NULL);
    if (in == NULL) return;
    for (int c = 0; c < channels; c++) {
        float *to = s->sound + (size_t) c * samples;
        for (int i = 0; i < samples; i++) to[i] = (float) in[i * channels + c] / 32768.f;
    }
    (*env)->ReleasePrimitiveArrayCritical(env, pcm, in, JNI_ABORT);
    ndi_audio a = {
            .rate = rate, .channels = channels, .samples = samples, .timecode = TIMECODE_NOW, .data = s->sound,
            .channel_stride = samples * (int) sizeof(float), .metadata = NULL, .timestamp = 0,
    };
    ndi.send_audio(s->send, &a);
}

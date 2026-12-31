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

/* ===== hanya untuk uji di emulator ===== */
#include <unistd.h>
#include <math.h>
#include <time.h>
#include <stdio.h>
typedef struct { const char *name; const char *groups; bool clock_video, clock_audio; } ndi_send_create;
JNIEXPORT jstring JNICALL Java_com_yuklive_app_video_ndi_CekNdi_send(JNIEnv *env, jclass clazz, jint seconds) {
    void *lib = dlopen("libndi.so", RTLD_NOW);
    if (!lib) return (*env)->NewStringUTF(env, "libndi.so");
    void *(*create)(const ndi_send_create *) = dlsym(lib, "NDIlib_send_create");
    void (*destroy)(void *) = dlsym(lib, "NDIlib_send_destroy");
    void (*video)(void *, const ndi_video *) = dlsym(lib, "NDIlib_send_send_video_v2");
    void (*audio)(void *, const ndi_audio *) = dlsym(lib, "NDIlib_send_send_audio_v2");
    int (*conns)(void *, uint32_t) = dlsym(lib, "NDIlib_send_get_no_connections");
    if (!create || !destroy || !video || !audio || !conns) return (*env)->NewStringUTF(env, "simbol");
    ndi_send_create c = {.name = "CEK", .groups = NULL, .clock_video = false, .clock_audio = false};
    void *s = create(&c);
    if (!s) return (*env)->NewStringUTF(env, "create");
    enum { W = 640, H = 360 };
    uint8_t *px = malloc(W * H * 4);
    float pcm[1600 * 2];
    int most = 0, frames = 0;
    double phase = 0;
    for (int f = 0; f < seconds * 30; f++) {
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            uint8_t *p = px + (y * W + x) * 4;
            int bar = (f * 6) % W;
            bool on = x >= bar && x < bar + 30;
            p[0] = on ? 255 : (uint8_t) (x * 255 / W); p[1] = on ? 255 : (uint8_t) (y * 255 / H); p[2] = on ? 255 : 160; p[3] = 255;
        }
        ndi_video v = {.width = W, .height = H, .fourcc = 'R' | 'G' << 8 | 'B' << 16 | 'A' << 24, .rate_n = 30, .rate_d = 1,
                       .aspect = 0, .format = 1, .timecode = INT64_MAX, .data = px, .stride = W * 4};
        video(s, &v);
        for (int i = 0; i < 1600; i++) { pcm[i] = pcm[1600 + i] = 0.3f * (float) sin(phase); phase += 2 * M_PI * 500 / 48000; }
        ndi_audio a = {.rate = 48000, .channels = 2, .samples = 1600, .timecode = INT64_MAX, .data = pcm, .channel_stride = 1600 * 4};
        audio(s, &a);
        int n = conns(s, 0);
        if (n > most) most = n;
        frames++;
        usleep(28000);
    }
    destroy(s);
    free(px);
    char out[96];
    snprintf(out, sizeof out, "terkirim %d gambar, penerima paling banyak %d", frames, most);
    return (*env)->NewStringUTF(env, out);
}

/*
 * Tambahan OPhoneLive: jatah jalur USB tiap capture card.
 *
 * Capture card murah selalu memesan paket terbesar (3072 byte per mikroframe), termasuk untuk 480p. USB 2.0 hanya
 * punya sekitar 6000 byte untuk semuanya, jadi kartu ketiga selalu ditolak. Gambar MJPEG sebenarnya jauh lebih kecil,
 * maka di sini pesanannya bisa dibatasi.
 */
#include "budget.h"
#include <jni.h>
#include <pthread.h>

#define DEVICES 128

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct { int limit, floor, packet, need, round; } table[DEVICES];

int uvc_budget_pick(const int *sizes, int count, int need, int limit) {
    int fit = -1, under = -1, smallest = -1, i;
    int capped = limit > 0 && limit < need;
    for (i = 0; i < count; i++) {
        if (sizes[i] <= 0) continue;
        if (sizes[i] >= need && (fit < 0 || sizes[i] < sizes[fit])) fit = i;
        if ((limit <= 0 || sizes[i] <= limit) && (under < 0 || sizes[i] > sizes[under])) under = i;
        if (smallest < 0 || sizes[i] < sizes[smallest]) smallest = i;
    }
    if (fit >= 0 && !capped && (limit <= 0 || sizes[fit] <= limit)) return fit;
    return under >= 0 ? under : smallest;
}

static int valid(int address) { return address >= 0 && address < DEVICES; }

void uvc_budget_limit(int address, int *limit, int *floor) {
    *limit = *floor = 0;
    if (!valid(address)) return;
    pthread_mutex_lock(&lock);
    *limit = table[address].limit;
    *floor = table[address].floor;
    pthread_mutex_unlock(&lock);
}

void uvc_budget_result(int address, int packet, int need) {
    if (!valid(address)) return;
    pthread_mutex_lock(&lock);
    table[address].packet = packet;
    table[address].need = need;
    table[address].round++;
    pthread_mutex_unlock(&lock);
}

JNIEXPORT void JNICALL
Java_com_yuklive_app_video_UsbShare_set(JNIEnv *env, jclass type, jint address, jint limit, jint floor) {
    if (!valid(address)) return;
    pthread_mutex_lock(&lock);
    table[address].limit = limit;
    table[address].floor = floor;
    table[address].packet = table[address].need = table[address].round = 0;
    pthread_mutex_unlock(&lock);
}

/** -1 = belum mulai; selain itu paket di 16 bit bawah dan permintaan kartunya di atasnya. */
JNIEXPORT jint JNICALL
Java_com_yuklive_app_video_UsbShare_get(JNIEnv *env, jclass type, jint address) {
    jint out = -1;
    if (!valid(address)) return out;
    pthread_mutex_lock(&lock);
    if (table[address].round) {
        int need = table[address].need > 0x7fff ? 0x7fff : table[address].need;
        out = (table[address].packet & 0xffff) | (need << 16);
    }
    pthread_mutex_unlock(&lock);
    return out;
}

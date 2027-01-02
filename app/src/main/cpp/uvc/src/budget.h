/* Tambahan OPhoneLive: jatah jalur USB tiap capture card. */
#ifndef OPL_BUDGET_H
#define OPL_BUDGET_H

/**
 * Pilih altsetting dari besar paketnya (byte per mikroframe; 0 = tidak mengirim apa pun).
 * @param need  yang diminta perangkatnya
 * @param limit paling besar yang boleh dipakai, 0 = bebas
 * @return nomor urutnya, -1 = tidak ada
 */
int uvc_budget_pick(const int *sizes, int count, int need, int limit);

/** Jatah untuk perangkat beralamat [address] di jalur USB. */
void uvc_budget_limit(int address, int *limit, int *floor);

/** Catat hasilnya supaya aplikasi bisa bertindak. packet = 0: tidak ada jatah yang tersisa. */
void uvc_budget_result(int address, int packet, int need);

#endif

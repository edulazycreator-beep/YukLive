package com.yuklive.app.video.ndi

import android.view.Surface

/**
 * Pustaka NDI lewat kode C sendiri (cpp/ndi_jni.c). Semua fungsi di bawah hanya boleh dipanggil setelah
 * [ready] bernilai true, dan satu penerima hanya boleh dipakai dari satu thread.
 */
internal object Ndi {
    /** Kenapa pustakanya tidak bisa dipakai; null = bisa, atau belum dicoba. */
    @Volatile var problem: String? = null
        private set

    /** Dipanggil di luar main thread karena memuat pustaka native. */
    val ready: Boolean by lazy {
        // Pustaka native yang gagal dimuat melempar Error, bukan Exception.
        problem = try {
            System.loadLibrary("ophone_ndi")
            load()
        } catch (t: Throwable) {
            t.message ?: t.javaClass.simpleName
        }
        problem == null
    }

    const val NONE = 0
    const val VIDEO = 1
    const val AUDIO = 2

    /** Teks untuk kode C: UTF-8 biasa. */
    fun bytes(s: String?): ByteArray? = s?.takeIf { it.isNotEmpty() }?.encodeToByteArray()

    /** Pengirim yang terlihat: nama → alamat (ip:port). */
    fun list(finder: Long): Map<String, String> = sources(finder).decodeToString().lineSequence()
        .filter { it.isNotEmpty() }.associate { it.substringBefore('\t') to it.substringAfter('\t', "") }

    @JvmStatic private external fun load(): String?
    @JvmStatic external fun version(): String
    @JvmStatic external fun openFinder(extraIps: ByteArray?): Long
    @JvmStatic external fun closeFinder(finder: Long)
    @JvmStatic private external fun sources(finder: Long): ByteArray

    /** [url] diisi = langsung menyambung ke alamat itu tanpa mencari dulu. @return 0 kalau gagal. */
    @JvmStatic external fun openReceiver(name: ByteArray?, url: ByteArray?, low: Boolean): Long
    @JvmStatic external fun closeReceiver(handle: Long)

    /** Tunggu kiriman berikutnya. [info]: lebar, tinggi, fps (pembilang, penyebut) atau rate, kanal, sampel. */
    @JvmStatic external fun next(handle: Long, timeoutMs: Int, info: IntArray): Int
    @JvmStatic external fun connections(handle: Long): Int
    @JvmStatic external fun draw(handle: Long, surface: Surface): Boolean
    @JvmStatic external fun samples(handle: Long, out: ShortArray): Int
}

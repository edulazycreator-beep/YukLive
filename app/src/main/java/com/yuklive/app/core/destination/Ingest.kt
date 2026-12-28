package com.yuklive.app.core.destination

/**
 * Alamat dan stream key yang siap dipakai encoder.
 *
 * Banyak "tidak bisa live" ternyata soal alamat: key yang disalin ikut membawa spasi atau alamat lengkap,
 * rtmp:// dipasangkan dengan server RTMPS, atau jaringannya memblokir salah satu jalur. Yang bisa dibetulkan
 * dibetulkan di sini, dan untuk YouTube selalu tersedia jalur kedua.
 */
object Ingest {
    const val YOUTUBE_SECURE = "rtmps://a.rtmps.youtube.com:443/live2"
    const val YOUTUBE_PLAIN = "rtmp://a.rtmp.youtube.com/live2"

    private val YoutubeKey = Regex("[A-Za-z0-9]{4}(-[A-Za-z0-9]{4}){3,5}")
    private val Hidden = Regex("[\\s\\p{Cf}\\p{Cc}\"“”]+")

    fun isYoutube(server: String): Boolean = host(server).let { it == "youtube.com" || it.endsWith(".youtube.com") }

    private fun host(url: String): String = url.trim().substringAfter("://").substringBefore('/').substringAfterLast('@').substringBefore(':').lowercase()

    /** Buang spasi, baris baru, dan huruf tak terlihat yang ikut tersalin. */
    fun cleanKey(raw: String, server: String = ""): String {
        var key = raw.replace(Hidden, "")
        // Yang disalin alamat lengkap: ambil bagian belakangnya saja.
        if (key.contains("://")) key = key.substringAfter("://").substringAfter('/', "").substringAfter('/', key)
        if (isYoutube(server)) {
            key = key.substringAfterLast('/')
            // Papan ketik sering membesarkan huruf pertama, sedangkan key YouTube selalu huruf kecil.
            if (YoutubeKey.matches(key)) key = key.lowercase()
        }
        return key.trim('/')
    }

    /** Bentuk key YouTube: empat huruf atau angka, beberapa kali, dipisah tanda hubung. */
    fun looksLikeYoutubeKey(raw: String): Boolean = YoutubeKey.matches(cleanKey(raw, YOUTUBE_SECURE))

    fun cleanServer(raw: String): String {
        val url = raw.replace(Hidden, "").trimEnd('/')
        if (!isYoutube(url)) return url
        // rtmp:// ke server RTMPS (atau sebaliknya) tersambung tapi tidak pernah dijawab.
        val path = url.substringAfter("://").substringAfter('/', "").ifEmpty { "live2" }
        val name = host(url)
        val port = url.substringAfter("://").substringBefore('/').substringAfter(':', "")
        return when {
            ".rtmps." in name -> "rtmps://$name:${port.ifEmpty { "443" }}/$path"
            ".rtmp." in name -> "rtmp://$name" + (if (port.isEmpty() || port == "443") "" else ":$port") + "/$path"
            else -> url
        }
    }

    /** Alamat lengkap: yang dipilih pengguna dulu, lalu jalur lain ke tujuan yang sama. */
    fun routes(server: String, key: String): List<String> {
        val first = cleanServer(server)
        val k = cleanKey(key, first)
        fun full(base: String) = if (k.isEmpty()) base else "$base/$k"
        if (!isYoutube(first)) return listOf(full(first))
        val other = if (first.startsWith("rtmps", ignoreCase = true)) YOUTUBE_PLAIN else YOUTUBE_SECURE
        return listOf(full(first), full(other))
    }

    /** Alamat server tanpa stream key, untuk ditampilkan atau dites. */
    fun servers(server: String): List<String> = routes(server, "")
}

/**
 * Pergantian jalur selama menyambung. Jalur diganti kalau gagal [limit] kali berturut-turut tanpa pernah
 * tersambung; setelah semuanya dicoba, kembali ke jalur pertama.
 */
class RoutePlan(val routes: List<String>, private val limit: Int = 2) {
    private var index = 0
    private var fails = 0
    val current: String get() = routes[index]

    fun connected() {
        fails = 0
    }

    /** @return true kalau jalurnya baru saja berganti. */
    fun failed(): Boolean {
        fails++
        if (routes.size < 2 || fails < limit) return false
        fails = 0
        index = (index + 1) % routes.size
        return true
    }
}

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
    private val Joined = Regex("([A-Za-z0-9]{4}){4,6}")
    private val Dashes = Regex("[\\u2010-\\u2015\\u2212_]")
    private val Hidden = Regex("[\\s\\p{Cf}\\p{Cc}\"“”]+")

    fun isYoutube(server: String): Boolean = host(server).let { it == "youtube.com" || it.endsWith(".youtube.com") }

    private fun host(url: String): String = url.trim().substringAfter("://").substringBefore('/').substringAfterLast('@').substringBefore(':').lowercase()

    /** Buang spasi, baris baru, dan huruf tak terlihat yang ikut tersalin. */
    fun cleanKey(raw: String, server: String = ""): String {
        var key = raw.replace(Hidden, "")
        // Yang disalin alamat lengkap: ambil bagian belakangnya saja.
        if (key.contains("://")) key = key.substringAfter("://").substringAfter('/', "").substringAfter('/', key)
        if (isYoutube(server)) {
            key = key.substringAfterLast('/').replace(Dashes, "-")
            // Tanda hubungnya hilang saat disalin atau diketik.
            if (Joined.matches(key)) key = key.chunked(4).joinToString("-")
            // Papan ketik sering membesarkan huruf pertama, sedangkan key YouTube selalu huruf kecil.
            if (YoutubeKey.matches(key)) key = key.lowercase()
        }
        return key.trim('/')
    }

    /** Bentuk key YouTube: empat huruf atau angka, beberapa kali, dipisah tanda hubung. */
    fun looksLikeYoutubeKey(raw: String): Boolean = YoutubeKey.matches(cleanKey(raw, YOUTUBE_SECURE))

    /**
     * YouTube hanya punya dua alamat yang benar. Yang tersimpan sering kali bukan itu: rtmp:// dipasangkan dengan
     * server RTMPS (tersambung tapi tidak pernah dijawab), alamat cadangan "?backup=1", key yang ikut tertempel di
     * belakang, tanpa rtmp:// di depan, atau alamat halaman YouTube Studio. Semuanya dikembalikan ke dua alamat itu.
     */
    fun cleanServer(raw: String): String {
        val url = raw.replace(Hidden, "").trimEnd('/')
        if (!isYoutube(url)) return url
        return if (".rtmp." in host(url)) YOUTUBE_PLAIN else YOUTUBE_SECURE
    }

    /** Stream key yang ikut tertempel di kolom alamat server YouTube; kosong kalau tidak ada. */
    fun keyIn(server: String): String {
        if (!isYoutube(server)) return ""
        return cleanKey(server.substringBefore('?').substringAfterLast('/'), YOUTUBE_SECURE).takeIf(YoutubeKey::matches).orEmpty()
    }

    /** Alamat lengkap: yang dipilih pengguna dulu, lalu jalur lain ke tujuan yang sama. */
    fun routes(server: String, key: String): List<String> {
        val first = cleanServer(server)
        val k = cleanKey(key, first).ifEmpty { keyIn(server) }
        fun full(base: String) = if (k.isEmpty()) base else "$base/$k"
        if (!isYoutube(first)) return listOf(full(first))
        val other = if (first.startsWith("rtmps", ignoreCase = true)) YOUTUBE_PLAIN else YOUTUBE_SECURE
        return listOf(full(first), full(other))
    }

    /** Alamat server tanpa stream key, untuk ditampilkan atau dites. */
    fun servers(server: String): List<String> = routes(server, "")
}

enum class YoutubeVerdict { KeyRefused, Blocked, OtherRoute, Unknown }

/**
 * Kenapa YouTube tidak tersambung. YouTube tidak pernah bilang "key salah": sambungannya langsung ditutup begitu key
 * diterima, jadi terlihat persis seperti gangguan jaringan. Bedanya baru ketahuan kalau server disapa tanpa key.
 *
 * @param answered jalur mana saja yang menjawab sapaan itu, urut seperti [RoutePlan.routes]
 */
fun judgeYoutube(reason: String, answered: List<Boolean>, current: Int): YoutubeVerdict {
    val r = reason.lowercase()
    val network = listOf("timeout", "timed out", "failed to connect", "refused", "unreachable", "resolve", "unknownhost", "no address", "ssl", "tls", "certificate", "handshake")
    return when {
        answered.none { it } -> YoutubeVerdict.Blocked
        answered.getOrNull(current) != true -> YoutubeVerdict.OtherRoute
        network.none { it in r } -> YoutubeVerdict.KeyRefused
        else -> YoutubeVerdict.Unknown
    }
}

/**
 * Pergantian jalur selama menyambung. Jalur diganti kalau gagal [limit] kali berturut-turut tanpa pernah
 * tersambung; setelah semuanya dicoba, kembali ke jalur pertama.
 */
class RoutePlan(val routes: List<String>, private val limit: Int = 2) {
    var index = 0
        private set
    private var fails = 0
    val current: String get() = routes[index]

    fun connected() {
        fails = 0
    }

    fun use(route: Int) {
        index = route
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

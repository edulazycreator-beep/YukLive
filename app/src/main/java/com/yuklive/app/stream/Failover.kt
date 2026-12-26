package com.yuklive.app.stream

/**
 * Memutuskan kapan siaran pindah ke scene cadangan dan kapan kembali.
 * Murni logika: dipanggil berkala dengan keadaan sekarang.
 */
class Failover(private val lostMs: Long = 3_000, private val backMs: Long = 3_000) {
    /** Pindahkan Program ke scene [sceneId]. */
    data class Action(val sceneId: String, val returning: Boolean)

    /** Scene yang ditinggalkan dan sedang ditunggu inputnya. */
    var from: String? = null
        private set
    private var arrived = false
    private var returning = false
    private var watched: String? = null
    private var seen = false
    private var since = 0L

    fun reset() {
        from = null
        arrived = false
        returning = false
        watched = null
        seen = false
        since = 0L
    }

    /**
     * @param healthy keadaan input utama sebuah scene; null = scene itu tidak punya input yang bisa putus.
     * @return aksi yang diulang terus sampai Program benar-benar berpindah.
     */
    fun tick(now: Long, program: String, fallback: String, healthy: (String) -> Boolean?): Action? {
        val origin = from
        if (origin == null) {
            if (program == fallback) {
                watched = null
                return null
            }
            if (program != watched) {
                watched = program
                seen = false
                since = 0L
            }
            when (healthy(program)) {
                null -> return null
                true -> {
                    seen = true
                    since = 0L
                }
                false -> {
                    // Input yang belum pernah menyala (masih menyambung) tidak dianggap putus.
                    if (!seen) return null
                    if (since == 0L) since = now
                    if (now - since >= lostMs) {
                        from = program
                        arrived = false
                        returning = false
                        since = 0L
                        return Action(fallback, false)
                    }
                }
            }
            return null
        }
        if (!arrived) {
            if (program == fallback) arrived = true
            else if (program == origin) return Action(fallback, false)
            else {
                reset()
                return null
            }
        }
        if (returning && program == origin) {
            reset()
            return null
        }
        // Pengguna memilih scene lain sendiri: ikuti pilihannya.
        if (program != fallback) {
            reset()
            return null
        }
        when (healthy(origin)) {
            true -> {
                if (since == 0L) since = now
                if (now - since >= backMs) {
                    returning = true
                    return Action(origin, true)
                }
            }
            else -> {
                since = 0L
                returning = false
            }
        }
        return null
    }
}

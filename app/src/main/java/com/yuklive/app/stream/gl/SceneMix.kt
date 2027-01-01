package com.yuklive.app.stream.gl

import android.os.SystemClock
import com.yuklive.app.core.settings.TransitionType
import com.yuklive.app.overlay.Scene

/** Posisi T-Bar (0 = scene lama, 1 = scene baru), dibaca semua jalur gambar yang ikut bercampur. */
class Hand {
    @Volatile var at = 0f
    @Volatile var done = false
}

/**
 * Satu tarikan jari hanya boleh memulai satu perpindahan. Tanpa ini, jari yang masih menahan T-Bar di ujung setelah
 * scene-nya berpindah langsung memindahkannya balik, lalu balik lagi, terus-menerus.
 */
class PullGate {
    private var spent = false

    /** Boleh mulai? Dari dekat ujung tidak: itu sisa tarikan sebelumnya. */
    fun opens(at: Float): Boolean = !spent && at > 0f && at <= 0.6f
    fun spend() {
        spent = true
    }
    fun lifted() {
        spent = false
    }
}

/**
 * Satu perpindahan scene. Dipakai bersama oleh gambar video, overlay siaran, dan panggung di layar HP, jadi
 * semuanya bergerak menurut jam yang sama dan berganti di gambar yang sama.
 *
 * Gambarnya tidak pernah menghitam: scene lama tetap tampil sampai yang baru siap, lalu keduanya dicampur.
 *
 * @param waitOverlay overlay siaran sedang dipakai: mulai setelah overlay scene baru selesai digambar.
 */
class SceneMix(
    val style: TransitionType, val duration: Long, val from: Scene, val to: Scene, waitOverlay: Boolean = false,
    /** T-Bar: kemajuannya mengikuti jari, bukan jam. */
    val hand: Hand? = null,
    private val asked: Long = SystemClock.elapsedRealtime(),
) {
    @Volatile private var waiting = waitOverlay

    /** Kapan campurannya dimulai; 0 = scene lama masih tampil utuh. */
    @Volatile var startedAt = 0L
        private set

    val started: Boolean get() = startedAt != 0L

    /** [program] sudah scene tujuannya. Di Studio Mode id-nya bisa sama dengan yang lama, jadi isinya ikut dibandingkan. */
    fun arrivedAt(program: Scene): Boolean = program === to || program.id == to.id && (from.id != to.id || program.layers == to.layers && program.verticalLayers == to.verticalLayers)

    /** Overlay scene baru sudah dikirim ke GPU. Boleh dari thread mana pun. */
    fun overlayReady() {
        waiting = false
    }

    /** Kemajuan di gambar siaran yang sedang disusun: video dan overlay-nya memakai angka yang sama persis. */
    @Volatile var progress = 0f
        private set

    /** Mulai kalau semuanya siap. Dipanggil di awal setiap gambar siaran. */
    fun begin(now: Long) {
        if (!started && (!waiting || now - asked > MAX_WAIT_MS)) startedAt = now
        progress = at(now)
    }

    /** Sejauh mana scene baru sudah tampil (0..1). */
    fun at(now: Long): Float = when {
        !started -> if (done(now)) 1f else 0f
        hand != null -> if (hand.done) 1f else hand.at
        duration <= 0L -> 1f
        else -> ((now - startedAt) / duration.toFloat()).coerceIn(0f, 1f)
    }

    /** Selesai, atau tidak pernah dimulai karena gambarnya sudah berhenti. */
    fun done(now: Long): Boolean = when {
        !started -> now - asked > GIVE_UP_MS
        hand != null -> hand.done
        else -> now - startedAt >= duration
    }

    private companion object {
        /** Overlay yang terlambat tidak boleh menahan perpindahan scene. */
        const val MAX_WAIT_MS = 150L
        const val GIVE_UP_MS = 1_000L
    }
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Posisi di antara [a] dan [b]; yang tidak bisa dicampur (putar, cermin) mengikuti tujuan. */
internal fun mix(a: VideoPlacement, b: VideoPlacement, t: Float): VideoPlacement = b.copy(
    left = lerp(a.left, b.left, t), top = lerp(a.top, b.top, t),
    right = lerp(a.right, b.right, t), bottom = lerp(a.bottom, b.bottom, t),
    cropL = lerp(a.cropL, b.cropL, t), cropT = lerp(a.cropT, b.cropT, t),
    cropR = lerp(a.cropR, b.cropR, t), cropB = lerp(a.cropB, b.cropB, t),
    alpha = lerp(a.alpha, b.alpha, t),
    brightness = lerp(a.brightness, b.brightness, t),
    contrast = lerp(a.contrast, b.contrast, t),
    saturation = lerp(a.saturation, b.saturation, t),
    borderWidth = lerp(a.borderWidth, b.borderWidth, t),
    corner = lerp(a.corner, b.corner, t),
)

/** Mulai dan berakhir pelan. */
internal fun ease(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3 - 2 * x)
}

/**
 * Susunan di tengah transisi bergerak ([t] 0..1). Input yang ada di kedua scene bergeser ke posisi
 * barunya, yang baru muncul perlahan, dan yang hilang memudar di lapisan paling atas.
 */
internal fun <T> blendScenes(
    from: List<T>, to: List<T>, t: Float, key: (T) -> String, placement: (T) -> VideoPlacement, with: (T, VideoPlacement) -> T,
): List<T> {
    // Input yang tampil di beberapa kotak dipasangkan menurut urutannya.
    fun keyed(list: List<T>): List<Pair<String, T>> {
        val count = HashMap<String, Int>()
        return list.map { item ->
            val n = count.merge(key(item), 1, Int::plus)
            "${key(item)}#$n" to item
        }
    }
    val before = keyed(from).toMap()
    val after = keyed(to)
    val e = ease(t)
    val moving = after.map { (k, item) ->
        val target = placement(item)
        val old = before[k]
        if (old != null) with(item, mix(placement(old), target, e))
        else with(item, target.copy(alpha = target.alpha * (e * 2).coerceAtMost(1f)))
    }
    val names = after.map { it.first }.toSet()
    val leaving = keyed(from).filter { it.first !in names }.map { (_, item) ->
        placement(item).let { p -> with(item, p.copy(alpha = p.alpha * (1 - e))) }
    }
    return moving + leaving
}

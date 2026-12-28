package com.yuklive.app.video.call

import android.content.Context
import com.yuklive.app.audio.AudioMixer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

enum class CallStatus {
    /** Menyiapkan sambungan. */
    Opening,
    /** Siap; tamu belum membuka tautannya. */
    Waiting,
    Live,
    /** Tersendat, sedang menyambung ulang. */
    Recovering,
    Left,
    /** HP ini tidak tersambung ke internet. */
    Offline,
    Failed,
}

data class CallState(
    val status: CallStatus = CallStatus.Opening,
    val guest: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val latencyMs: Int = 0,
    val videoOn: Boolean = false,
    /** Tamu mematikan kameranya (atau memang tidak punya). */
    val cameraOff: Boolean = false,
)

/**
 * OPLCall: tamu jarak jauh masuk siaran lewat tautan di browser, tanpa memasang aplikasi. Satu input = satu
 * tamu dengan tautan tetap. Gambar dan suaranya dikirim langsung antar perangkat; layanan VDO.Ninja hanya
 * mempertemukan keduanya, dan menjadi perantara kalau jaringannya tidak bisa tersambung langsung.
 */
@Singleton
class CallHub @Inject constructor(@ApplicationContext private val context: Context, private val mixer: AudioMixer) {
    private val _states = MutableStateFlow<Map<String, CallState>>(emptyMap())
    val states: StateFlow<Map<String, CallState>> = _states.asStateFlow()

    /** Tanda pengenal panjang dan acak: hanya yang diberi tautan yang bisa masuk. */
    fun newId(): String {
        val random = SecureRandom()
        return buildString { repeat(16) { append(LETTERS[random.nextInt(LETTERS.length)]) } }
    }

    /**
     * Tautan yang dikirim ke tamu: langsung ke pilihan kamera, tinggal menekan START. Tanpa autostart, supaya
     * tamu sempat melihat dirinya dulu sebelum masuk siaran.
     */
    fun link(id: String): String = "$GUEST_PAGE?push=${guest(id)}&view=${host(id)}&webcam&quality=1"

    fun isLive(id: String): Boolean = _states.value[id]?.status == CallStatus.Live

    internal fun source(id: String) = CallVideoSource(context, mixer, id, ::update)

    private fun update(id: String, change: (CallState?) -> CallState?) = _states.update { all ->
        val next = change(all[id])
        if (next == null) all - id else all + (id to next)
    }

    internal companion object {
        const val LETTERS = "abcdefghjkmnpqrstuvwxyz23456789"
        const val GUEST_PAGE = "https://vdo.ninja/"
        fun guest(id: String) = "opl${id}g"
        fun host(id: String) = "opl${id}h"
    }
}

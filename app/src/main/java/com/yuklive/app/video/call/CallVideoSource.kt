package com.yuklive.app.video.call

import android.content.Context
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.WebViewAssetLoader
import com.yuklive.app.audio.AudioChannel
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.audio.PcmRing
import com.yuklive.app.audio.PcmUtils
import com.yuklive.app.video.PageVideoSource
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject

/**
 * Satu tamu OPLCall. Sambungannya dijalankan halaman assets/call: gambarnya menjadi input video, suaranya
 * masuk ke kanal Panggilan di mixer, dan tamu mendengar siaran tanpa suaranya sendiri supaya tidak bergema.
 */
class CallVideoSource internal constructor(
    context: Context,
    private val mixer: AudioMixer,
    private val id: String,
    private val update: (String, (CallState?) -> CallState?) -> Unit,
) : PageVideoSource(context, W, H) {
    /** Suara siaran yang menunggu dikirim ke tamu. */
    private val back = PcmRing(RATE)
    @Volatile private var input: AudioMixer.MediaInput? = null

    /** false = tamu hanya tampil di Preview / multiview; suaranya belum ikut tayang. */
    @Volatile var audible = false
        set(value) {
            field = value
            applyGain()
        }

    var volume = 1f
        set(value) {
            field = value
            applyGain()
        }

    private fun applyGain() {
        input?.gain = if (audible) volume else 0f
    }

    private val assets = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context)).build()

    override fun address() = "https://${WebViewAssetLoader.DEFAULT_DOMAIN}/assets/call/host.html" +
        "?guest=${CallHub.guest(id)}&me=${CallHub.host(id)}&name=OPhoneLive"

    override fun intercept(request: WebResourceRequest): WebResourceResponse? = assets.shouldInterceptRequest(request.url)

    /** Halaman ini tidak pernah pindah alamat. */
    override fun allow(request: WebResourceRequest) = false

    override fun prepare(view: WebView) {
        update(id) { CallState() }
        input = mixer.openMediaInput(AudioChannel.Call).also { lane ->
            lane.onReturn = { samples, length, rate, channels -> back.write(PcmUtils.convert(samples, length, rate, channels, RATE, 1)) }
        }
        applyGain()
        view.addJavascriptInterface(Host(), "CallHost")
    }

    // Sambungannya harus tetap berjalan walau scene-nya sedang tidak tampil.
    override fun parked(view: WebView) {
        audible = false
    }

    override fun pageClosed() {
        input?.close()
        input = null
        back.clear()
        update(id) { null }
    }

    /** Dipanggil halaman, di thread JavaScript. */
    private inner class Host {
        private val chunk = ShortArray(CHUNK)
        private val bytes = ByteBuffer.allocate(CHUNK * 2).order(ByteOrder.LITTLE_ENDIAN)

        /** Suara tamu masuk ([heard], boleh kosong), suara siaran keluar. */
        @JavascriptInterface
        fun exchange(heard: String): String {
            if (heard.isNotEmpty() && heard.length <= MAX_CHUNK) {
                runCatching { Base64.decode(heard, Base64.NO_WRAP) }.getOrNull()?.let { raw ->
                    val pcm = ShortArray(raw.size / 2)
                    ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm)
                    input?.push(pcm, pcm.size, RATE, 1)
                }
            }
            // Jangan sampai suara di tamu makin lama makin telat.
            back.trim(RATE / 5)
            val n = back.read(chunk, CHUNK)
            if (n <= 0) return ""
            bytes.clear()
            bytes.asShortBuffer().put(chunk, 0, n)
            return Base64.encodeToString(bytes.array(), 0, n * 2, Base64.NO_WRAP)
        }

        @JavascriptInterface
        fun event(type: String, data: String) {
            val o = runCatching { JSONObject(data) }.getOrNull() ?: return
            when (type) {
                "status" -> {
                    val s = when (o.optString("status")) {
                        "waiting" -> CallStatus.Waiting
                        "live" -> CallStatus.Live
                        "recovering" -> CallStatus.Recovering
                        "left" -> CallStatus.Left
                        "offline" -> CallStatus.Offline
                        "failed" -> CallStatus.Failed
                        else -> CallStatus.Opening
                    }
                    change { it.copy(status = s) }
                }
                "name" -> change { it.copy(guest = o.optString("name").take(40)) }
                "video" -> change { it.copy(videoOn = o.optBoolean("on"), cameraOff = o.optBoolean("off"), width = o.optInt("width"), height = o.optInt("height")) }
                "latency" -> change { it.copy(latencyMs = o.optInt("ms")) }
            }
        }

        private fun change(f: (CallState) -> CallState) {
            if (input != null) update(id) { f(it ?: CallState()) }
        }
    }

    private companion object {
        const val W = 1280
        const val H = 720
        const val RATE = 48_000
        const val CHUNK = 960
        const val MAX_CHUNK = 60_000
    }
}

package com.yuklive.app.video

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Surface
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource

/**
 * Input "Halaman web" (seperti Browser Source di OBS): notifikasi donasi, skor, atau situs apa pun.
 * Halaman ditampilkan di layar virtual milik aplikasi yang hasilnya langsung menjadi tekstur video.
 *
 * Layar virtual tidak punya transparansi. Untuk halaman berlatar transparan, latarnya diberi warna
 * [background] yang kemudian dihapus oleh chroma key layer.
 */
class WebVideoSource(private val context: Context, private val mixer: com.yuklive.app.audio.AudioMixer) : VideoSource() {
    private val main = Handler(Looper.getMainLooper())
    private var display: VirtualDisplay? = null
    private var surface: Surface? = null
    private var page: Page? = null
    @Volatile private var running = false

    private var sound: com.yuklive.app.video.web.WebAudioBridge? = null

    /** false = hanya tampil di Preview / multiview; suaranya tidak boleh ikut tayang. */
    @Volatile var audible: Boolean = false
        set(value) {
            field = value
            sound?.audible = value
        }

    /** Volume input ini (0..2). */
    var volume: Float = 1f
        set(value) {
            field = value
            sound?.level = value
        }

    /** Dipanggil di main thread. */
    var url: String = ""
        set(value) {
            if (field == value) return
            field = value
            page?.load(value)
        }

    var background: Int = Color.WHITE
        set(value) {
            if (field == value) return
            field = value
            page?.web?.setBackgroundColor(value)
        }

    fun reload() {
        page?.web?.reload()
    }

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        close()
        surfaceTexture.setDefaultBufferSize(W, H)
        val s = Surface(surfaceTexture)
        surface = s
        val manager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        // 160 dpi: 1 piksel halaman = 1 piksel video, seperti kanvas 1920x1080 di OBS.
        val d = manager.createVirtualDisplay(
            "OPhoneLive-web", W, H, 160, s, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
        ) ?: error("layar virtual ditolak")
        display = d
        openPage(d.display)
        running = true
    }

    private fun openPage(d: Display) {
        page = Page(context, d).also {
            it.show()
            it.load(url)
        }
    }

    override fun stop() {
        running = false
        close()
    }

    private fun close() {
        page?.close()
        page = null
        runCatching { display?.release() }
        display = null
        surface?.release()
        surface = null
    }

    override fun release() = stop()

    override fun isRunning(): Boolean = running

    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    private inner class Page(context: Context, display: Display) : Presentation(context, display) {
        var web: WebView? = null
            private set

        @SuppressLint("SetJavaScriptEnabled")
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            window?.apply {
                addFlags(
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setType(WindowManager.LayoutParams.TYPE_PRIVATE_PRESENTATION)
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            val v = WebView(this.context)
            v.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            v.isVerticalScrollBarEnabled = false
            v.isHorizontalScrollBarEnabled = false
            v.setBackgroundColor(background)
            val bridge = com.yuklive.app.video.web.WebAudioBridge(context.applicationContext, mixer).also {
                it.audible = audible
                it.level = volume
            }
            sound = bridge
            v.addJavascriptInterface(bridge, com.yuklive.app.video.web.WebAudioBridge.NAME)
            // Dipasang sebelum skrip halaman mana pun, termasuk di dalam iframe.
            val early = androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)
            if (early) androidx.webkit.WebViewCompat.addDocumentStartJavaScript(v, com.yuklive.app.video.web.WebAudioBridge.SCRIPT, setOf("*"))
            v.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    bridge.reset()
                    if (!early) view.evaluateJavascript(com.yuklive.app.video.web.WebAudioBridge.SCRIPT, null)
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    request.url.scheme != "http" && request.url.scheme != "https"

                // Tanpa ini, halaman yang kehabisan memori ikut mematikan aplikasi (dan siaran).
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    main.post {
                        if (page !== this@Page) return@post
                        close()
                        this@WebVideoSource.display?.display?.let { d -> runCatching { openPage(d) } }
                    }
                    return true
                }
            }
            web = v
            setContentView(v)
        }

        fun load(address: String) {
            web?.loadUrl(address.ifBlank { "about:blank" })
        }

        fun close() {
            val v = web
            web = null
            sound?.close()
            sound = null
            runCatching { dismiss() }
            runCatching { v?.destroy() }
        }
    }

    private companion object {
        const val W = 1920
        const val H = 1080
    }
}

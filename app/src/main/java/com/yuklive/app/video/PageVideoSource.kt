package com.yuklive.app.video

import android.graphics.Bitmap
import android.webkit.WebChromeClient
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
import android.view.MotionEvent
import android.view.Surface
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource

/**
 * Input yang gambarnya berasal dari sebuah halaman: halaman web dan OPLCall. Halaman ditampilkan di layar
 * virtual milik aplikasi yang hasilnya langsung menjadi tekstur video.
 *
 * [stop] hanya melepas permukaannya; halamannya sendiri tetap hidup sampai [close], jadi pindah scene atau
 * mulai live tidak memuat ulang halaman dan tidak memutus panggilan.
 */
abstract class PageVideoSource(protected val context: Context, private val pageWidth: Int, private val pageHeight: Int) : VideoSource() {
    protected val main = Handler(Looper.getMainLooper())
    private var display: VirtualDisplay? = null
    private var surface: Surface? = null
    private var page: Page? = null
    @Volatile private var running = false

    protected val web: WebView? get() = page?.web

    /** Pasang pengaturan dan jembatan ke halaman, sebelum alamat pertama dibuka. */
    protected abstract fun prepare(view: WebView)

    protected abstract fun address(): String

    protected open fun pageStarted(view: WebView) = Unit
    protected open fun pageFinished(view: WebView, url: String) = Unit
    protected open fun intercept(request: WebResourceRequest): WebResourceResponse? = null
    protected open fun allow(request: WebResourceRequest): Boolean = request.url.scheme == "http" || request.url.scheme == "https"

    /** Halaman ditutup; bersihkan yang dipasang di [prepare]. */
    protected open fun pageClosed() = Unit

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        surfaceTexture.setDefaultBufferSize(pageWidth, pageHeight)
        val old = surface
        val s = Surface(surfaceTexture)
        surface = s
        val d = display
        if (d != null) {
            d.surface = s
            page?.web?.onResume()
            // Halaman yang diam tidak menggambar sendiri; minta satu gambar untuk permukaan yang baru.
            page?.web?.postInvalidate()
        } else {
            val manager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            // 160 dpi: 1 piksel halaman = 1 piksel video.
            val v = manager.createVirtualDisplay(
                "OPhoneLive-page", pageWidth, pageHeight, 160, s, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
            ) ?: error("layar virtual ditolak")
            display = v
            openPage(v.display)
        }
        old?.release()
        running = true
    }

    private fun openPage(d: Display) {
        page = Page(context, d).also {
            it.show()
            it.web?.loadUrl(address().ifBlank { "about:blank" })
        }
    }

    override fun stop() {
        running = false
        runCatching { display?.surface = null }
        surface?.release()
        surface = null
        page?.web?.let(::parked)
    }

    /** Tidak sedang tampil di mana pun. */
    protected open fun parked(view: WebView) = view.onPause()

    /** Tutup halamannya. Setelah ini [start] membuka halaman baru. */
    fun close() {
        if (running) stop()
        page?.close()
        page = null
        runCatching { display?.release() }
        display = null
    }

    override fun release() = close()

    override fun isRunning(): Boolean = running

    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    /** Sentuhan dari layar kontrol; koordinatnya sudah dalam piksel halaman. */
    fun touch(event: MotionEvent) {
        page?.web?.dispatchTouchEvent(event)
    }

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
            v.setBackgroundColor(Color.BLACK)
            // Tanpa ini, video yang belum diputar tampil sebagai kotak abu-abu bergambar tombol putar.
            v.webChromeClient = object : WebChromeClient() {
                override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            }
            v.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) = pageStarted(view)
                override fun onPageFinished(view: WebView, url: String?) = pageFinished(view, url.orEmpty())
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = intercept(request)
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = !allow(request)

                // Tanpa ini, halaman yang kehabisan memori ikut mematikan aplikasi (dan siaran).
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    main.post {
                        if (page !== this@Page) return@post
                        close()
                        this@PageVideoSource.display?.display?.let { d -> runCatching { openPage(d) } }
                    }
                    return true
                }
            }
            web = v
            prepare(v)
            setContentView(v)
        }

        fun close() {
            val v = web
            web = null
            pageClosed()
            runCatching { dismiss() }
            runCatching { v?.destroy() }
        }
    }
}

package com.yuklive.app.video.deck

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.pdf.PdfRenderer
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.Display
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import com.yuklive.app.R
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Mengubah PowerPoint (.pptx) dan PDF menjadi satu gambar per slide.
 *
 * PowerPoint digambar oleh halaman di assets/deck pada layar virtual, lalu layarnya dipotret. Di bawah
 * gambar ada garis berwarna yang berbeda untuk tiap slide: potret baru diambil setelah warnanya cocok, jadi
 * slide yang belum selesai digambar tidak pernah ikut tersimpan.
 */
internal class DeckConverter(private val context: Context) {
    class Shape(val pages: Int, val width: Int, val height: Int)

    suspend fun convert(uri: Uri, dir: File, onProgress: (Int, Int) -> Unit): Shape {
        val source = File(dir, SOURCE)
        try {
            val head = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { i -> source.outputStream().use { i.copyTo(it) } } ?: throw DeckException(R.string.deck_failed)
                ByteArray(8).also { b -> source.inputStream().use { it.read(b) } }
            }
            return when {
                head.startsWith("%PDF") -> withContext(Dispatchers.IO) { pdf(source, dir, onProgress) }
                head.startsWith("PK") -> {
                    val isDeck = withContext(Dispatchers.IO) { runCatching { ZipFile(source).use { it.getEntry("ppt/presentation.xml") != null } }.getOrDefault(false) }
                    if (!isDeck) throw DeckException(R.string.deck_not_supported)
                    pptx(dir, onProgress)
                }
                // Format .ppt lama, atau .pptx yang diberi kata sandi.
                head[0] == 0xD0.toByte() && head[1] == 0xCF.toByte() -> throw DeckException(R.string.deck_old_format)
                else -> throw DeckException(R.string.deck_not_supported)
            }
        } finally {
            source.delete()
        }
    }

    private fun ByteArray.startsWith(s: String) = s.indices.all { this[it] == s[it].code.toByte() }

    private fun save(bmp: Bitmap, dir: File, page: Int) {
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        File(dir, "s${page + 1}.webp").outputStream().use { bmp.compress(format, 94, it) }
        val small = Bitmap.createScaledBitmap(bmp, THUMB, (THUMB * bmp.height / bmp.width).coerceAtLeast(1), true)
        File(dir, "t${page + 1}.webp").outputStream().use { small.compress(format, 80, it) }
        if (small !== bmp) small.recycle()
    }

    // ---------------------------------------------------------------- PDF

    private fun pdf(file: File, dir: File, onProgress: (Int, Int) -> Unit): Shape {
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(fd)
        } catch (e: SecurityException) {
            fd.close()
            throw DeckException(R.string.deck_password)
        }
        renderer.use { r ->
            val pages = min(r.pageCount, MAX_PAGES)
            if (pages == 0) throw DeckException(R.string.deck_empty)
            var w = 0
            var h = 0
            for (i in 0 until pages) {
                r.openPage(i).use { p ->
                    val fit = min(WIDTH / p.width.toFloat(), HEIGHT / p.height.toFloat())
                    if (i == 0) {
                        w = (p.width * fit).roundToInt().coerceIn(2, WIDTH)
                        h = (p.height * fit).roundToInt().coerceIn(2, HEIGHT)
                    }
                    // Halaman dengan ukuran lain ditaruh di tengah bentuk halaman pertama.
                    val scale = min(w / p.width.toFloat(), h / p.height.toFloat())
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    p.render(bmp, null, Matrix().apply {
                        setScale(scale, scale)
                        postTranslate((w - p.width * scale) / 2, (h - p.height * scale) / 2)
                    }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    save(bmp, dir, i)
                    bmp.recycle()
                }
                onProgress(i + 1, pages)
            }
            return Shape(pages, w, h)
        }
    }

    // ---------------------------------------------------------------- PowerPoint

    private suspend fun pptx(dir: File, onProgress: (Int, Int) -> Unit): Shape {
        val thread = HandlerThread("DeckShots").also { it.start() }
        val camera = Camera(Handler(thread.looper))
        try {
            return withContext(Dispatchers.Main.immediate) {
                val manager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
                val display = manager.createVirtualDisplay(
                    "OPhoneLive-deck", WIDTH, HEIGHT + STRIP, 160, camera.surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
                ) ?: throw DeckException(R.string.deck_failed)
                val page = Page(context, display.display, dir)
                try {
                    page.show()
                    val shape = withTimeout(60_000) { page.opened.await() }
                    val pages = min(shape.pages, MAX_PAGES)
                    if (pages == 0) throw DeckException(R.string.deck_empty)
                    onProgress(0, pages)
                    for (i in 0 until pages) {
                        val shot = camera.expect(i + 1)
                        page.show(i)
                        val bmp = withTimeout(30_000) { shot.await() }
                        coroutineContext.ensureActive()
                        withContext(Dispatchers.IO) {
                            val cut = if (bmp.width == shape.width && bmp.height == shape.height) bmp else Bitmap.createBitmap(bmp, 0, 0, shape.width, shape.height)
                            save(cut, dir, i)
                            if (cut !== bmp) cut.recycle()
                            bmp.recycle()
                        }
                        onProgress(i + 1, pages)
                    }
                    Shape(pages, shape.width, shape.height)
                } catch (e: TimeoutCancellationException) {
                    throw DeckException(R.string.deck_failed)
                } finally {
                    page.close()
                    display.release()
                }
            }
        } finally {
            camera.close()
            thread.quitSafely()
        }
    }

    /** Memotret layar virtual begitu warna penandanya cocok dengan slide yang ditunggu. */
    private class Camera(handler: Handler) {
        private val reader = ImageReader.newInstance(WIDTH, HEIGHT + STRIP, PixelFormat.RGBA_8888, 3)
        val surface get() = reader.surface
        @Volatile private var wanted: Pair<Int, CompletableDeferred<Bitmap>>? = null

        init {
            reader.setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                image.use { look(it) }
            }, handler)
        }

        fun expect(mark: Int): CompletableDeferred<Bitmap> = CompletableDeferred<Bitmap>().also { wanted = mark to it }

        private fun look(image: Image) {
            val (mark, result) = wanted ?: return
            val plane = image.planes[0]
            val at = (HEIGHT + STRIP / 2) * plane.rowStride + 40 * plane.pixelStride
            val r = plane.buffer.get(at).toInt() and 0xFF
            val g = plane.buffer.get(at + 1).toInt() and 0xFF
            val b = plane.buffer.get(at + 2).toInt() and 0xFF
            if (abs(r - mark % 16 * 16) > 6 || abs(g - (mark shr 4) * 16) > 6 || abs(b - 128) > 6) return
            wanted = null
            val bmp = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, HEIGHT + STRIP, Bitmap.Config.ARGB_8888)
            plane.buffer.rewind()
            bmp.copyPixelsFromBuffer(plane.buffer)
            result.complete(bmp)
        }

        fun close() {
            wanted = null
            reader.close()
        }
    }

    private class Opened(val pages: Int, val width: Int, val height: Int)

    private class Page(context: Context, display: Display, private val dir: File) : Presentation(context, display) {
        val opened = CompletableDeferred<Opened>()
        private var web: WebView? = null

        private val assets = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .addPathHandler("/file/", WebViewAssetLoader.InternalStoragePathHandler(context, dir))
            .build()

        /** Dipanggil dari halaman, di thread JavaScript. */
        private inner class Host {
            @JavascriptInterface fun loaded() {
                web?.post { web?.evaluateJavascript("openDeck('/file/$SOURCE')", null) }
            }
            @JavascriptInterface fun opened(pages: Int, width: Int, height: Int, @Suppress("UNUSED_PARAMETER") paths: String) {
                opened.complete(Opened(pages, width.coerceIn(2, WIDTH), height.coerceIn(2, HEIGHT)))
            }
            @JavascriptInterface fun failed(reason: String) {
                Log.w("Deck", reason)
                opened.completeExceptionally(DeckException(R.string.deck_failed))
            }
        }

        fun show(page: Int) {
            web?.evaluateJavascript("showSlide($page)", null)
        }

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
            val v = WebView(context)
            v.settings.apply {
                javaScriptEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                allowFileAccess = false
                allowContentAccess = false
                // Ukuran huruf besar di setelan HP tidak boleh menggeser isi slide.
                textZoom = 100
            }
            v.isVerticalScrollBarEnabled = false
            v.isHorizontalScrollBarEnabled = false
            v.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    // Isi file tidak boleh memuat apa pun dari internet.
                    assets.shouldInterceptRequest(request.url) ?: if (request.url.scheme?.startsWith("http") == true) WebResourceResponse("text/plain", "utf-8", null) else null

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    opened.completeExceptionally(DeckException(R.string.deck_failed))
                    return true
                }
            }
            v.addJavascriptInterface(Host(), "DeckHost")
            web = v
            setContentView(v)
            v.loadUrl("https://${WebViewAssetLoader.DEFAULT_DOMAIN}/assets/deck/index.html")
        }

        fun close() {
            val v = web
            web = null
            runCatching { dismiss() }
            runCatching { v?.destroy() }
        }
    }

    private companion object {
        const val SOURCE = "source"
        const val WIDTH = 1920
        const val HEIGHT = 1080
        const val STRIP = 8
        const val THUMB = 320
        /** Penanda warna slide hanya cukup untuk 255 nomor. */
        const val MAX_PAGES = 250
    }
}

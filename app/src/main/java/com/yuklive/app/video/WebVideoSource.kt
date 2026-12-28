package com.yuklive.app.video

import android.content.Context
import android.graphics.Color
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.video.web.WebAudioBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Halaman yang sedang terbuka, untuk layar kontrol. */
data class WebPageState(val url: String = "", val title: String = "", val canGoBack: Boolean = false, val canGoForward: Boolean = false, val loading: Boolean = true)

/**
 * Input "Halaman web" (seperti Browser Source di OBS): notifikasi donasi, skor, atau situs apa pun.
 *
 * Layar virtual tidak punya transparansi. Untuk halaman berlatar transparan, latarnya diberi warna
 * [background] yang kemudian dihapus oleh chroma key layer.
 */
class WebVideoSource(context: Context, private val mixer: AudioMixer) : PageVideoSource(context, W, H) {
    private var sound: WebAudioBridge? = null

    private val _page = MutableStateFlow(WebPageState())
    val page: StateFlow<WebPageState> = _page.asStateFlow()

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
            web?.loadUrl(value.ifBlank { "about:blank" })
        }

    var background: Int = Color.WHITE
        set(value) {
            if (field == value) return
            field = value
            web?.setBackgroundColor(value)
        }

    override fun address() = url

    override fun prepare(view: WebView) {
        view.setBackgroundColor(background)
        // Cubitan di layar kontrol memperbesar halamannya.
        view.settings.setSupportZoom(true)
        view.settings.builtInZoomControls = true
        view.settings.displayZoomControls = false
        val bridge = WebAudioBridge(context.applicationContext, mixer).also {
            it.audible = audible
            it.level = volume
        }
        sound = bridge
        view.addJavascriptInterface(bridge, WebAudioBridge.NAME)
        // Dipasang sebelum skrip halaman mana pun, termasuk di dalam iframe.
        if (early) WebViewCompat.addDocumentStartJavaScript(view, WebAudioBridge.SCRIPT, setOf("*"))
    }

    private val early get() = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    override fun pageStarted(view: WebView) {
        sound?.reset()
        if (!early) view.evaluateJavascript(WebAudioBridge.SCRIPT, null)
        report(view, loading = true)
    }

    override fun pageFinished(view: WebView, url: String) = report(view, loading = false)

    private fun report(view: WebView, loading: Boolean) {
        _page.value = WebPageState(view.url.orEmpty(), view.title.orEmpty(), view.canGoBack(), view.canGoForward(), loading)
    }

    override fun parked(view: WebView) {
        audible = false
        super.parked(view)
    }

    override fun pageClosed() {
        sound?.close()
        sound = null
    }

    // ---------------------------------------------------------------- Kontrol dari Studio

    fun reload() {
        web?.reload()
    }

    fun back() {
        web?.goBack()
    }

    fun forward() {
        web?.goForward()
    }

    /** Buka alamat lain tanpa mengubah alamat awal input ini. */
    fun open(address: String) {
        web?.loadUrl(address)
    }

    /** Ketik [text] di kolom yang sedang dipilih di halaman. */
    fun type(text: String) {
        web?.evaluateJavascript("$FOCUSED;(function(t){$INSERT})(${org.json.JSONObject.quote(text)})", null)
    }

    /** Enter atau hapus satu huruf di kolom yang sedang dipilih. */
    fun press(key: Key) {
        web?.evaluateJavascript("$FOCUSED;(function(k){$PRESS})('${key.name}')", null)
    }

    fun scroll(pages: Float) {
        web?.evaluateJavascript("window.scrollBy({top: innerHeight * $pages, behavior: 'smooth'})", null)
    }

    enum class Key { Enter, Backspace }

    companion object {
        const val W = 1920
        const val H = 1080

        /** Kolom yang sedang dipilih, juga di dalam komponen web. */
        private const val FOCUSED = "window.__oplFocus=function(){var e=document.activeElement;while(e&&e.shadowRoot&&e.shadowRoot.activeElement)e=e.shadowRoot.activeElement;return e}"

        private const val INSERT = """
            var e=window.__oplFocus(); if(!e||e===document.body) return;
            if(document.execCommand('insertText',false,t)) return;
            if('value' in e){
              var p=e instanceof HTMLTextAreaElement?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;
              var a=e.selectionStart; if(a==null) a=e.value.length; var b=e.selectionEnd; if(b==null) b=a;
              Object.getOwnPropertyDescriptor(p,'value').set.call(e,e.value.slice(0,a)+t+e.value.slice(b));
              e.dispatchEvent(new Event('input',{bubbles:true}));
            }"""

        private const val PRESS = """
            var e=window.__oplFocus()||document.body, code=k==='Enter'?13:8;
            function fire(n){return e.dispatchEvent(new KeyboardEvent(n,{key:k,code:k,keyCode:code,which:code,bubbles:true,cancelable:true}))}
            var go=fire('keydown'); if(k==='Enter') go=fire('keypress')&&go;
            if(go){
              if(k==='Backspace') document.execCommand('delete');
              else if(e.tagName==='TEXTAREA'||e.isContentEditable) document.execCommand('insertLineBreak');
              else if(e.form){ if(e.form.requestSubmit) e.form.requestSubmit(); else e.form.submit(); }
              else if(e.click&&e!==document.body) e.click();
            }
            fire('keyup');"""
    }
}

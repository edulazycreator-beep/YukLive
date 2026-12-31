package com.yuklive.app.video.web

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.yuklive.app.audio.AudioMixer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/**
 * Memasukkan suara halaman web ke mixer siaran. WebView tidak menyediakan jalan resmi untuk itu, jadi
 * sebuah skrip kecil ([SCRIPT]) dipasang sebelum halaman berjalan:
 * - Elemen <audio>/<video>: alamat berkasnya dikirim ke sini lalu diputar oleh pemutar aplikasi, dan
 *   suara aslinya di halaman dimatikan.
 * - Web Audio (dipakai banyak halaman notifikasi): hasil akhirnya dikirim ke sini sebagai PCM.
 */
class WebAudioBridge(private val context: Context, private val mixer: AudioMixer) {
    private val main = Handler(Looper.getMainLooper())
    private val players = HashMap<String, ExoPlayer>()
    private val files = HashMap<String, File>()
    /** Satu jalur mixer per sumber suara, supaya suara yang bersamaan tidak saling menyela. */
    private val lanes = HashMap<String, AudioMixer.MediaInput>()
    @Volatile private var closed = false

    /** false = halaman hanya tampil di Preview / multiview; suaranya tidak boleh ikut tayang. */
    @Volatile var audible = false

    /** Volume seluruh halaman (0..2). */
    var level = 1f
        set(value) {
            field = value
            synchronized(lanes) { lanes.values.forEach { it.gain = value } }
        }

    private fun lane(id: String): AudioMixer.MediaInput? = synchronized(lanes) {
        if (closed) null else lanes.getOrPut(id) { mixer.openMediaInput().also { it.gain = level } }
    }

    // ---- dipanggil dari halaman (thread JavaScript)

    @JavascriptInterface
    fun play(id: String, url: String, positionSec: Double, volume: Double, loop: Boolean) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        main.post { start(id, url, positionSec, volume, loop) }
    }

    /** Berkas buatan halaman (blob: / data:) dikirim utuh sebagai base64. */
    @JavascriptInterface
    fun playData(id: String, base64: String, positionSec: Double, volume: Double, loop: Boolean) {
        if (base64.length > MAX_BASE64) return
        val bytes = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull() ?: return
        val file = File.createTempFile("web", ".audio", context.cacheDir).apply { writeBytes(bytes) }
        main.post {
            if (closed) {
                file.delete()
                return@post
            }
            start(id, Uri.fromFile(file).toString(), positionSec, volume, loop)
            files[id] = file
        }
    }

    @JavascriptInterface
    fun pause(id: String) {
        main.post { stop(id) }
    }

    @JavascriptInterface
    fun volume(id: String, value: Double) {
        main.post { gains[id] = value.coerceIn(0.0, 1.0).toFloat() }
    }

    /** PCM 16-bit stereo selang-seling dari Web Audio. */
    @JavascriptInterface
    fun pcm(id: String, base64: String, rate: Int) {
        if (!audible || rate !in 8_000..192_000 || base64.length > MAX_PCM) return
        val bytes = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull() ?: return
        val shorts = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        lane(id)?.push(shorts, shorts.size, rate, 2)
    }

    // ---- main thread

    private val gains = ConcurrentHashMap<String, Float>()

    private fun start(id: String, url: String, positionSec: Double, volume: Double, loop: Boolean) {
        stop(id)
        val out = lane(id) ?: return
        gains[id] = volume.coerceIn(0.0, 1.0).toFloat()
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(TeeAudioProcessor(Tap(id, out)))).build()
        }
        players[id] = ExoPlayer.Builder(context, renderers).build().apply {
            this.volume = 0f
            trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
            repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            setMediaItem(MediaItem.fromUri(url), (positionSec.coerceAtLeast(0.0) * 1000).toLong())
            playWhenReady = true
            prepare()
        }
    }

    private fun stop(id: String) {
        players.remove(id)?.release()
        files.remove(id)?.delete()
        gains.remove(id)
        synchronized(lanes) { lanes.remove(id) }?.close()
    }

    /** Halaman baru dibuka: semua suara halaman lama berhenti. */
    fun reset() {
        (players.keys + synchronized(lanes) { lanes.keys.toSet() }).toSet().forEach(::stop)
    }

    fun close() {
        closed = true
        reset()
    }

    private inner class Tap(private val id: String, private val out: AudioMixer.MediaInput) : TeeAudioProcessor.AudioBufferSink {
        private var rate = 48_000
        private var channels = 2
        private var encoding = C.ENCODING_PCM_16BIT

        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            rate = sampleRateHz
            channels = channelCount
            this.encoding = encoding
        }

        override fun handleBuffer(buffer: ByteBuffer) {
            if (!audible) return
            val gain = gains[id] ?: 1f
            val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            val pcm = when (encoding) {
                C.ENCODING_PCM_16BIT -> b.asShortBuffer().let { sb -> ShortArray(sb.remaining()) { (sb.get(it) * gain).toInt().toShort() } }
                C.ENCODING_PCM_FLOAT -> b.asFloatBuffer().let { fb ->
                    ShortArray(fb.remaining()) { (fb.get(it).coerceIn(-1f, 1f) * gain * 32767f).toInt().toShort() }
                }
                else -> return
            }
            if (pcm.isNotEmpty()) out.push(pcm, pcm.size, rate, channels)
        }
    }

    companion object {
        const val NAME = "OPhoneAudio"
        private const val MAX_BASE64 = 28_000_000 // sekitar 20 MB
        private const val MAX_PCM = 1_000_000

        val SCRIPT = """
(function () {
  var A = window.$NAME;
  if (!A || window.__ophoneAudio) return;
  window.__ophoneAudio = true;
  var next = Math.floor(Math.random() * 1e9);
  var P = HTMLMediaElement.prototype;
  var mutedDesc = Object.getOwnPropertyDescriptor(P, 'muted');
  var volumeDesc = Object.getOwnPropertyDescriptor(P, 'volume');
  var state = new WeakMap();
  function info(el) {
    var s = state.get(el);
    if (!s) { s = { id: 'el' + (next++), muted: mutedDesc.get.call(el), playing: false, routed: false }; state.set(el, s); }
    return s;
  }
  // Yang dilihat halaman tetap nilai aslinya, walau suara di speaker dimatikan.
  Object.defineProperty(P, 'muted', {
    configurable: true, enumerable: true,
    get: function () { return info(this).muted; },
    set: function (v) {
      var s = info(this); s.muted = !!v;
      if (s.routed) A.volume(s.id, s.muted ? 0 : volumeDesc.get.call(this)); else mutedDesc.set.call(this, !!v);
    }
  });
  Object.defineProperty(P, 'volume', {
    configurable: true, enumerable: true,
    get: function () { return volumeDesc.get.call(this); },
    set: function (v) { volumeDesc.set.call(this, v); var s = info(this); if (s.routed && !s.muted) A.volume(s.id, v); }
  });
  function began(el) {
    var s = info(el); if (s.playing || s.graph) return; s.playing = true;
    var src = el.currentSrc || el.src || ''; if (!src) return;
    var vol = s.muted ? 0 : volumeDesc.get.call(el);
    if (/^https?:/.test(src)) {
      s.routed = true; mutedDesc.set.call(el, true);
      A.play(s.id, src, el.currentTime || 0, vol, !!el.loop);
    } else if (/^(blob|data):/.test(src)) {
      fetch(src).then(function (r) { return r.blob(); }).then(function (b) {
        var fr = new FileReader();
        fr.onload = function () {
          if (!s.playing) return;
          s.routed = true; mutedDesc.set.call(el, true);
          A.playData(s.id, String(fr.result).split(',')[1] || '', el.currentTime || 0, vol, !!el.loop);
        };
        fr.readAsDataURL(b);
      }).catch(function () {});
    }
  }
  function ended(el) {
    var s = info(el); if (!s.playing) return; s.playing = false;
    if (s.routed) { s.routed = false; A.pause(s.id); mutedDesc.set.call(el, s.muted); }
  }
  function watch(el) {
    var s = info(el); if (s.watched) return; s.watched = true;
    el.addEventListener('playing', function () { began(el); });
    // Di akhir berkas peramban juga mengirim 'pause'; pemutar aplikasi dibiarkan selesai sendiri.
    el.addEventListener('pause', function () { if (el.ended) s.playing = false; else ended(el); });
    el.addEventListener('ended', function () { s.playing = false; });
    el.addEventListener('emptied', function () { ended(el); });
    el.addEventListener('seeking', function () { if (!el.loop) ended(el); });
  }
  var play = P.play;
  P.play = function () { watch(this); return play.apply(this, arguments); };
  document.addEventListener('play', function (e) { if (e.target instanceof HTMLMediaElement) watch(e.target); }, true);

  // Web Audio: sadap tepat sebelum speaker.
  if (!window.AudioNode) return;
  var connect = AudioNode.prototype.connect, disconnect = AudioNode.prototype.disconnect;
  var taps = new WeakMap();
  function tap(ctx) {
    var t = taps.get(ctx); if (t) return t;
    var id = 'ctx' + (next++);
    t = ctx.createScriptProcessor(4096, 2, 2);
    t.onaudioprocess = function (e) {
      var l = e.inputBuffer.getChannelData(0), r = e.inputBuffer.getChannelData(1), n = l.length, loud = false;
      var out = new Int16Array(n * 2);
      for (var i = 0; i < n; i++) {
        var a = Math.max(-1, Math.min(1, l[i])), b = Math.max(-1, Math.min(1, r[i]));
        out[i * 2] = a * 32767; out[i * 2 + 1] = b * 32767;
        if (out[i * 2] || out[i * 2 + 1]) loud = true;
      }
      if (!loud) return; // keluaran dibiarkan senyap, jadi speaker tidak ikut berbunyi
      var bytes = new Uint8Array(out.buffer), s = '';
      for (var k = 0; k < bytes.length; k += 8192) s += String.fromCharCode.apply(null, bytes.subarray(k, k + 8192));
      A.pcm(id, btoa(s), ctx.sampleRate);
    };
    connect.call(t, ctx.destination);
    taps.set(ctx, t);
    return t;
  }
  function isSpeaker(node) {
    return node instanceof AudioDestinationNode && !(window.OfflineAudioContext && node.context instanceof OfflineAudioContext);
  }
  // Elemen yang masuk ke Web Audio sudah tersadap di sana, jangan diputar dua kali.
  var wrap = AudioContext.prototype.createMediaElementSource;
  AudioContext.prototype.createMediaElementSource = function (el) {
    ended(el); info(el).graph = true;
    return wrap.apply(this, arguments);
  };
  AudioNode.prototype.connect = function (to) {
    if (isSpeaker(to)) { connect.call(this, tap(to.context)); return to; }
    return connect.apply(this, arguments);
  };
  AudioNode.prototype.disconnect = function (to) {
    if (to && isSpeaker(to)) { try { return disconnect.call(this, tap(to.context)); } catch (e) { return; } }
    return disconnect.apply(this, arguments);
  };
})();
""".trim()
    }
}

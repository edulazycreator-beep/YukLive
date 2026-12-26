package com.yuklive.app.stream

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.core.destination.DestinationRepository
import com.yuklive.app.core.device.NetworkUtils
import com.yuklive.app.overlay.OverlayRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

data class RemoteState(val running: Boolean = false, val url: String? = null, val pin: String = "")

/**
 * Remote control lewat Wi-Fi: server HTTP kecil di port 8080. Buka alamatnya di browser HP/laptop
 * lain dalam jaringan yang sama untuk ganti scene, mulai/akhiri live, rekam, mute, marker, transisi.
 * Setiap permintaan wajib membawa PIN 4 digit yang tampil di aplikasi.
 */
@Singleton
class RemoteControl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: StreamEngine,
    private val overlay: OverlayRepository,
    private val destinations: DestinationRepository,
    private val mixer: AudioMixer,
) {
    private val _state = MutableStateFlow(RemoteState())
    val state: StateFlow<RemoteState> = _state.asStateFlow()
    private var server: ServerSocket? = null
    private var thread: Thread? = null
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun start() {
        if (server != null) return
        val pin = String.format("%04d", Random.nextInt(0, 10000))
        val socket = runCatching { ServerSocket(PORT) }.getOrElse { runCatching { ServerSocket(PORT + 1) }.getOrNull() } ?: return
        server = socket
        val ip = NetworkUtils.localIpv4()
        _state.value = RemoteState(true, ip?.let { "http://$it:${socket.localPort}" }, pin)
        thread = Thread({
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                // Browser sering membuka koneksi cadangan tanpa mengirim apa pun, atau menutupnya di
                // tengah jalan. Itu wajar dan tidak boleh menutup aplikasi.
                Thread({ runCatching { handle(client) } }, "RemoteClient").start()
            }
        }, "RemoteServer").also { it.start() }
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        thread = null
        _state.value = RemoteState()
    }

    private fun handle(client: Socket) = client.use { sock ->
        sock.soTimeout = 5000
        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
        val request = reader.readLine() ?: return@use
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
        }
        val parts = request.split(" ")
        if (parts.size < 2) return@use
        val target = parts[1]
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "").split('&').filter { it.contains('=') }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        val out = sock.getOutputStream()
        fun respond(code: Int, type: String, body: String) {
            val bytes = body.toByteArray()
            out.write(
                ("HTTP/1.1 $code OK\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n" +
                    "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(),
            )
            out.write(bytes)
            out.flush()
        }
        if (path == "/" || path == "/index.html") {
            respond(200, "text/html", PAGE)
            return@use
        }
        if (query["pin"] != _state.value.pin) {
            Thread.sleep(500) // memperlambat tebakan PIN
            respond(403, "application/json", """{"error":"PIN salah"}""")
            return@use
        }
        val result = runCatching { onMain { api(path, query) } }.getOrElse { JSONObject().put("error", it.message) }
        respond(200, "application/json", result.toString())
    }

    private fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        var result: Result<T>? = null
        val lock = Object()
        main.post {
            synchronized(lock) {
                result = runCatching(block)
                lock.notifyAll()
            }
        }
        synchronized(lock) { while (result == null) lock.wait(3000) }
        return result!!.getOrThrow()
    }

    private fun api(path: String, q: Map<String, String>): JSONObject {
        when (path) {
            "/api/scene" -> q["id"]?.let { engine.transitionToScene(it) }
            "/api/live" -> if (engine.state.value.isActive) engine.endLive() else {
                val dest = runBlocking { destinations.current().selected }
                if (dest != null) engine.goLive(dest)
            }
            "/api/rec" -> engine.toggleRecording()
            "/api/mute" -> mixer.setMasterMuted(!mixer.state.value.masterMuted)
            "/api/marker" -> engine.addMarker()
            "/api/replay" -> engine.playReplay()
            "/api/score" -> q["id"]?.let { engine.changeScore(it, q["team"] == "b", if (q["d"] == "-1") -1 else 1) }
            "/api/state" -> Unit
        }
        return snapshot()
    }

    private fun snapshot(): JSONObject {
        val st = engine.state.value
        val stats = engine.stats.value
        val program = engine.programScene.value
        return JSONObject()
            .put("phase", st.phase::class.simpleName)
            .put("live", st.isActive)
            .put("recording", st.recording)
            .put("bitrate", stats.bitrateKbps)
            .put("quality", stats.quality.name)
            .put("muted", mixer.state.value.masterMuted)
            .put("markers", engine.markers.value.size)
            .put("program", program.id)
            .put("replaying", st.replaying)
            .put("scores", JSONArray().apply {
                (program.layers + overlay.document.value.scenes.flatMap { it.layers })
                    .filter { it.type == com.yuklive.app.overlay.LayerType.Scoreboard }
                    .distinctBy { it.text to it.subText }
                    .forEach { put(JSONObject().put("id", it.id).put("a", it.text).put("b", it.subText).put("sa", it.scoreA).put("sb", it.scoreB)) }
            })
            .put("scenes", JSONArray().apply {
                overlay.document.value.scenes.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) }
            })
    }

    companion object {
        const val PORT = 8080

        private val PAGE = """
<!doctype html><html lang="id"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<title>OPhoneLive Remote</title>
<style>
*{box-sizing:border-box;margin:0;font-family:system-ui,sans-serif}
body{background:#14080E;color:#fff;padding:16px;max-width:560px;margin:auto}
h1{font-size:18px;letter-spacing:.08em;margin-bottom:12px}
.bar{display:flex;gap:8px;align-items:center;margin-bottom:16px;flex-wrap:wrap}
.badge{border:1px solid #34242C;padding:4px 10px;font-size:12px;letter-spacing:.08em}
.live{background:#FF3B30;border-color:#FF3B30}
.grid{display:grid;grid-template-columns:1fr 1fr;gap:8px;margin-bottom:16px}
button{background:#20131A;color:#fff;border:1px solid #34242C;border-radius:999px;padding:16px;font-size:15px;font-weight:600;letter-spacing:.04em}
button.on{background:#fff;color:#14080E}
button.red{background:#FF3B30;border-color:#FF3B30}
label{font-size:11px;letter-spacing:.12em;color:#B0A3A9;display:block;margin:8px 0}
input{background:#20131A;color:#fff;border:1px solid #34242C;padding:12px;font-size:20px;width:120px;letter-spacing:.3em}
#err{color:#FF3B30;font-size:13px;margin:8px 0}
</style></head><body>
<h1>OPHONELIVE REMOTE</h1>
<div id="login"><label>PIN DI APLIKASI</label><input id="pin" inputmode="numeric" maxlength="4"><div id="err"></div>
<button onclick="save()">Masuk</button></div>
<div id="app" style="display:none">
<div class="bar"><span id="phase" class="badge">OFFLINE</span><span id="bitrate" class="badge"></span><span id="rec" class="badge"></span></div>
<div class="grid">
<button id="bLive" onclick="call('live')">GO LIVE</button>
<button id="bRec" onclick="call('rec')">REKAM</button>
<button id="bMute" onclick="call('mute')">MUTE</button>
<button onclick="call('marker')">+ MARKER</button>
<button id="bReplay" onclick="call('replay')">PUTAR ULANG</button>
</div>
<div id="scores"></div>
<label>SCENE</label><div id="scenes" class="grid"></div>
</div>
<script>
let pin=localStorage.getItem('pin')||'';
function save(){pin=document.getElementById('pin').value;localStorage.setItem('pin',pin);refresh()}
async function call(p,extra){
 try{const r=await fetch('/api/'+p+'?pin='+pin+(extra||''));const j=await r.json();
 if(j.error){document.getElementById('err').textContent=j.error;show(false);return}render(j)}catch(e){}
}
function show(a){document.getElementById('login').style.display=a?'none':'block';document.getElementById('app').style.display=a?'block':'none'}
function render(s){show(true);
 const ph=document.getElementById('phase');ph.textContent=s.live?'LIVE':'OFFLINE';ph.className='badge'+(s.live?' live':'');
 document.getElementById('bitrate').textContent=s.live?(s.bitrate+' kbps · '+s.quality):'';
 document.getElementById('rec').textContent=s.recording?'● REC':'';
 const bl=document.getElementById('bLive');bl.textContent=s.live?'AKHIRI LIVE':'GO LIVE';bl.className=s.live?'red':'on';
 document.getElementById('bRec').className=s.recording?'red':'';
 document.getElementById('bMute').className=s.muted?'red':'';
 document.getElementById('bMute').textContent=s.muted?'UNMUTE':'MUTE';
 const br=document.getElementById('bReplay');br.className=s.replaying?'red':'';br.textContent=s.replaying?'STOP REPLAY':'PUTAR ULANG';
 const sb=document.getElementById('scores');sb.innerHTML='';
 (s.scores||[]).forEach(x=>{const l=document.createElement('label');l.textContent='SKOR';sb.appendChild(l);
  const g=document.createElement('div');g.className='grid';
  [['a',x.a,x.sa],['b',x.b,x.sb]].forEach(([t,n,v])=>{const d=document.createElement('div');
   const h=document.createElement('div');h.textContent=n+' '+v;h.style.cssText='text-align:center;font-size:20px;font-weight:700;margin-bottom:6px';d.appendChild(h);
   const w=document.createElement('div');w.className='grid';w.style.marginBottom='0';
   [['-1','−1'],['1','+1']].forEach(([k,c])=>{const b=document.createElement('button');b.textContent=c;if(k==='1')b.className='on';
    b.onclick=()=>call('score','&id='+encodeURIComponent(x.id)+'&team='+t+'&d='+k);w.appendChild(b)});
   d.appendChild(w);g.appendChild(d)});
  sb.appendChild(g)});
 const sc=document.getElementById('scenes');sc.innerHTML='';
 s.scenes.forEach(x=>{const b=document.createElement('button');b.textContent=x.name;if(x.id===s.program)b.className='on';
  b.onclick=()=>call('scene','&id='+encodeURIComponent(x.id));sc.appendChild(b)});
}
function refresh(){call('state')}
if(pin){refresh()}setInterval(()=>{if(pin)refresh()},2000);
</script></body></html>
"""
    }
}

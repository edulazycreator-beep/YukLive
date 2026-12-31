package com.yuklive.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.yuklive.app.audio.AudioChannel
import com.yuklive.app.audio.MusicTrack
import com.yuklive.app.core.project.ProjectState
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.LayerAnim
import com.yuklive.app.overlay.LayerDefaults
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.Scene
import com.yuklive.app.overlay.fittedTo
import com.yuklive.app.overlay.OverlayImages
import com.yuklive.app.ui.theme.Palettes
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.video.ndi.CekNdi
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class CekHp {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = inst.targetContext
    private val ui = UiDevice.getInstance(inst)
    private val args = InstrumentationRegistry.getArguments()
    private val dir = File(ctx.getExternalFilesDir(null), "cek").apply { deleteRecursively(); mkdirs() }
    private val cek by lazy { EntryPointAccessors.fromApplication(ctx.applicationContext, CekEntry::class.java) }
    private val only = args.getString("langkah")?.split(',')?.toSet()
    private var n = 0

    private fun say(s: String) = s.chunked(3500).forEach { Log.e("CEKHP", it) }
    private fun shot(name: String) {
        Thread.sleep(700)
        ui.takeScreenshot(File(dir, "%02d-%s.png".format(++n, name)), 0.5f, 90)
    }
    private fun <T> main(f: () -> T): T {
        var r: Result<T>? = null
        inst.runOnMainSync { r = runCatching(f) }
        return r!!.getOrThrow()
    }
    private fun step(name: String, f: () -> Unit) {
        if (only != null && name !in only && name != "studio" && name != "potret") return
        val t = SystemClock.elapsedRealtime()
        try {
            f()
            say("LANGKAH $name selesai ${SystemClock.elapsedRealtime() - t} ms")
        } catch (e: Throwable) {
            say("LANGKAH $name GAGAL ${Log.getStackTraceString(e)}")
            shot("gagal-$name")
        }
    }
    private fun str(id: Int): String = ctx.createConfigurationContext(android.content.res.Configuration(ctx.resources.configuration).apply { setLocale(java.util.Locale.forLanguageTag("id")) }).getString(id)
    // Tab dan tombol ditulis dengan huruf besar semua.
    private fun any(text: String) = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(text), java.util.regex.Pattern.CASE_INSENSITIVE or java.util.regex.Pattern.UNICODE_CASE)
    /** Pohon aksesibilitas yang tersimpan sering ketinggalan setelah halaman digulir. */
    private fun fresh() { runCatching { inst.uiAutomation.clearCache() } }
    private fun find(text: String, wait: Long = 4000): androidx.test.uiautomator.UiObject2? {
        fresh()
        return ui.wait(Until.findObject(By.text(any(text))), wait) ?: ui.findObject(By.desc(any(text)))
    }
    private fun tap(text: String, wait: Long = 4000): Boolean {
        val o = ui.findObject(By.desc(any(text))) ?: find(text, wait)
        if (o == null) { say("tidak ada di layar: $text"); return false }
        val b = runCatching { o.visibleBounds }.getOrNull() ?: runCatching { find(text, wait)!!.visibleBounds }.getOrNull() ?: run { say("berubah terus: $text"); return false }
        ui.click(b.centerX(), b.centerY())
        Thread.sleep(900)
        return true
    }
    private fun until(ms: Long, f: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < end) { if (f()) return true; Thread.sleep(150) }
        return f()
    }
    private fun file(asset: String): File = File(ctx.filesDir, "cek/$asset").also { f ->
        f.parentFile!!.mkdirs()
        if (!f.exists()) inst.context.assets.open(asset).use { i -> f.outputStream().use { i.copyTo(it) } }
    }
    /** Gulir halaman sampai [text] terlihat. */
    private fun seek(text: String): Boolean {
        repeat(16) { i ->
            fresh()
            val seen = runCatching { ui.findObjects(By.clazz("android.widget.TextView")).mapNotNull { runCatching { it.text }.getOrNull() } }.getOrDefault(emptyList())
            if (seen.any { it.equals(text, true) }) return true
            say("GULIR $i cari=$text terlihat=${seen.joinToString("|") { it.take(24) }}")
            ui.swipe(ui.displayWidth / 2, ui.displayHeight * 65 / 100, ui.displayWidth / 2, ui.displayHeight * 40 / 100, 60); Thread.sleep(900)
        }
        return false
    }
    private var portrait = false
    private val frame get() = if (portrait) 9f / 16f else 16f / 9f
    /** Studio harus terbuka; sesudah tombol kembali bisa saja sudah di Beranda. */
    private fun studio() {
        ui.findObject(By.text("Wait"))?.let { say("dialog sistem ditutup"); it.click(); Thread.sleep(1500) }
        if (ui.currentPackageName != ctx.packageName) { say("aplikasi dibuka lagi dari ${ui.currentPackageName}"); ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(3000) }
        fun here() = ui.findObject(By.text(any(str(R.string.dock_tab_controls)))) != null || ui.findObject(By.desc(any(str(R.string.multiview_title)))) != null || ui.findObject(By.text(any(str(R.string.multiview_title)))) != null
        repeat(3) { if (!here() && ui.findObject(By.text(any(str(R.string.tab_studio)))) == null) { ui.pressBack(); Thread.sleep(1200) } }
        if (!here()) { say("Studio dibuka lagi"); tap(str(R.string.tab_studio)); Thread.sleep(4000) }
    }
    private fun scene(name: String, vararg layers: OverlayLayer): String {
        studio()
        val s = Scene(name = name, layers = layers.map { if (it.type == LayerType.Video && it.w == 1f && it.h == 1f) it.fittedTo(frame) else it })
        main { cek.overlay().update { d -> d.copy(scenes = (d.scenes + s).takeLast(6), activeSceneId = s.id) } }
        Thread.sleep(1500)
        return s.id
    }
    private fun edit(id: String, change: (OverlayLayer) -> OverlayLayer) = main { cek.overlay().updateSceneLayers(cek.overlay().document.value.activeScene.id) { l -> l.map { if (it.id == id) change(it) else it } } }
    private fun layer(id: String) = cek.overlay().document.value.activeScene.layers.first { it.id == id }
    private fun color(c: Int, name: String = "Warna") = LayerDefaults.video(SourceKind.Color, null, name).copy(fillColor = c)
    private fun screen(): Bitmap = inst.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
    private fun near(a: Int, b: Int, t: Int = 24) = abs(Color.red(a) - Color.red(b)) < t && abs(Color.green(a) - Color.green(b)) < t && abs(Color.blue(a) - Color.blue(b)) < t
    /** Letak panggung di layar: kotak yang berwarna [c]. */
    private fun area(c: Int): android.graphics.Rect {
        val b = screen(); val r = android.graphics.Rect(b.width, b.height, 0, 0)
        for (y in 0 until b.height step 4) for (x in 0 until b.width step 4) if (near(b.getPixel(x, y), c)) r.union(x, y)
        return r
    }
    private fun count(r: android.graphics.Rect, c: Int): Int { val b = screen(); var k = 0; for (y in r.top until r.bottom step 3) for (x in r.left until r.right step 3) if (near(b.getPixel(x, y), c, 40)) k++; return k }

    /** Pemakaian CPU per thread aplikasi (persen dari satu inti) selama [ms]. */
    private fun cpu(name: String, ms: Long = 8000) {
        fun read(): Map<String, Long> { val m = HashMap<String, Long>(); File("/proc/self/task").listFiles()?.forEach { t -> runCatching { val s = File(t, "stat").readText(); val c = s.substring(s.indexOf('(') + 1, s.lastIndexOf(')')); val f = s.substring(s.lastIndexOf(')') + 2).split(' '); m["${t.name} $c"] = f[11].toLong() + f[12].toLong() } }; return m }
        fun gpu(): String = runCatching { val o = inst.uiAutomation.executeShellCommand("top -b -n 1 -q -o %CPU,ARGS -m 7"); android.os.ParcelFileDescriptor.AutoCloseInputStream(o).bufferedReader().readText().lines().filter { it.isNotBlank() }.joinToString(" | ") { it.trim().take(60) } }.getOrDefault("")
        val a = read(); val t0 = SystemClock.elapsedRealtime(); Thread.sleep(ms); val b = read(); val dt = SystemClock.elapsedRealtime() - t0
        val d = b.map { (k, v) -> k.substringAfter(' ') to (v - (a[k] ?: 0L)) * 10 }.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }.filter { it.value > 0 }.entries.sortedByDescending { it.value }
        say("CPU $name: total=${"%.1f".format(d.sumOf { it.value } * 100f / dt)}% " + d.take(16).joinToString { "${it.key}=${"%.1f".format(it.value * 100f / dt)}" })
        say("CPU $name perf=${cek.engine().perf.value} sistem: ${gpu()}")
    }

    private fun arah(portrait: Boolean) {
        this.portrait = portrait
        runBlocking { cek.settings().update { it.copy(orientation = if (portrait) com.yuklive.app.core.settings.StreamOrientation.Portrait else com.yuklive.app.core.settings.StreamOrientation.Landscape) } }
        Thread.sleep(4500)
    }

    /** Pemakai memori terbesar menurut kernel. */
    private fun peta(n: String) {
        var name = ""; val sum = HashMap<String, Int>(); val big = ArrayList<Pair<Int, String>>(); var size = 0; var range = ""
        File("/proc/self/smaps").forEachLine { l ->
            if (l.matches(Regex("^[0-9a-f]+-[0-9a-f]+ .*"))) { val c = l.trim().split(Regex(" +"), 6); range = c[0] + " " + c[1]; name = c.getOrNull(5) ?: "(tanpa nama)" }
            else if (l.startsWith("Size:")) size = l.filter(Char::isDigit).toInt()
            else if (l.startsWith("Pss:")) { val k = l.filter(Char::isDigit).toInt(); sum[name] = (sum[name] ?: 0) + k; if (k > 1500) big += k to "$range $name ukuran=$size" }
        }
        sum.entries.sortedByDescending { it.value }.take(14).forEach { say("PETA $n ${it.value} kB ${it.key}") }
        big.sortedByDescending { it.first }.take(24).forEach { say("BESAR $n ${it.first} kB ${it.second}") }
    }

    @Suppress("UNCHECKED_CAST")
    private fun pro(on: Boolean, old: com.yuklive.app.core.license.LicenseState? = null): com.yuklive.app.core.license.LicenseState {
        val lm = cek.license(); val f = lm.javaClass.getDeclaredField("_state").apply { isAccessible = true }.get(lm) as kotlinx.coroutines.flow.MutableStateFlow<com.yuklive.app.core.license.LicenseState>
        val now = f.value; f.value = if (on) now.copy(open = false, plan = com.yuklive.app.core.license.Plan.Year, lastDay = 21_180) else old!!; return now
    }

    @Test fun semua() {
        Configurator.getInstance().setWaitForIdleTimeout(300)
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        ui.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 20_000)
        Thread.sleep(6000)
        main { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("id")) }
        Thread.sleep(3000)
        step("beranda") { shot("beranda") }
        step("studio") { ui.findObject(By.text("Wait"))?.let { it.click(); Thread.sleep(1500) }; tap(str(R.string.tab_studio)); Thread.sleep(6000); shot("studio") }

        step("potret") { arah(true); shot("potret") }

        step("tab") {
            listOf(R.string.dock_tab_scenes, R.string.dock_tab_overlay, R.string.dock_tab_audio, R.string.dock_tab_controls).forEach { t -> tap(str(t)); shot("tab-" + str(t)) }
            tap(str(R.string.dock_tab_overlay))
        }

        step("ndi") {
            val sent = Thread { say("pengirim NDI: " + CekNdi.send(45)) }
            val hub = cek.ndi(); val lama = pro(true)
            hub.acquire()
            until(15_000) { hub.state.value.version.isNotEmpty() || hub.state.value.problem != null }
            say("ndi versi='${hub.state.value.version}' masalah=${hub.state.value.problem}")
            if (hub.state.value.problem == null) {
                sent.start()
                until(25_000) { hub.state.value.sources.isNotEmpty() }
                say("ndi terlihat=${hub.state.value.addresses}")
                hub.state.value.sources.firstOrNull()?.let { name ->
                    scene("NDI", LayerDefaults.video(SourceKind.Ndi, name, name))
                    say("ndi menyala=${until(20_000) { hub.isPlaying(name) }} ${hub.links.value}")
                    Thread.sleep(2500)
                    var top = 0f; repeat(60) { Thread.sleep(50); top = maxOf(top, cek.mixer().level(AudioChannel.Network)) }
                    say("ndi ${hub.links.value} suara paling keras dalam 3 detik=$top")
                    shot("ndi")
                }
            }
            hub.release()
            pro(false, lama)
        }

        step("overlay") {
            val bg = color(0xFFFF00FF.toInt())
            val kinds = listOf(LayerAnim.None, LayerAnim.Fade, LayerAnim.Slide, LayerAnim.Pop)
            val boxes = kinds.mapIndexed { i, a ->
                LayerDefaults.create(LayerType.Text, "T-$a").copy(text = "$a", x = 0.2f + 0.2f * i, y = 0.3f, textSize = 0.09f, bgEnabled = true, bgColor = Color.YELLOW, textColor = Color.BLACK, animIn = a, animOut = a)
            }
            scene("Tampil", bg, *boxes.toTypedArray())
            Thread.sleep(1500)
            val stage = area(0xFFFF00FF.toInt())
            say("panggung=$stage layar=${ui.displayWidth}x${ui.displayHeight}")
            val full = count(stage, Color.YELLOW)
            shot("overlay-tampil")
            main { cek.engine().toggleRecording() }
            Thread.sleep(2500)
            boxes.forEach { b ->
                val before = count(stage, Color.YELLOW)
                edit(b.id) { it.copy(visible = false) }
                Thread.sleep(1300)
                val gone = count(stage, Color.YELLOW)
                edit(b.id) { it.copy(visible = true) }
                Thread.sleep(1300)
                say("tutup/tampil ${b.name}: $before -> $gone -> ${count(stage, Color.YELLOW)}")
            }
            boxes.forEach { b -> edit(b.id) { it.copy(visible = false) } }
            Thread.sleep(1500)
            say("semua ditutup: ${count(stage, Color.YELLOW)} dari $full")
            shot("overlay-tutup")
            boxes.forEach { b -> edit(b.id) { it.copy(visible = true) } }
            Thread.sleep(1500)
            say("semua tampil lagi: ${count(stage, Color.YELLOW)}")
            // Lewat tombol mata di daftar overlay
            tap(str(R.string.dock_tab_overlay))
            tap(str(R.string.dock_toggle_visible)); Thread.sleep(1200)
            shot("overlay-tombol-mata")
            tap(str(R.string.dock_toggle_visible))
            Thread.sleep(800)
            main { cek.engine().toggleRecording() }
            Thread.sleep(3500)
        }

        step("geser") {
            val bg = color(0xFFFF00FF.toInt())
            val t = LayerDefaults.create(LayerType.Text, "Judul").copy(text = "GESER", x = 0.5f, y = 0.25f, textSize = 0.12f, bgEnabled = true, bgColor = Color.YELLOW, textColor = Color.BLACK)
            scene("Geser", bg, t)
            Thread.sleep(1200)
            val r = area(0xFFFF00FF.toInt())
            fun px(x: Float) = (r.left + r.width() * x).toInt()
            fun py(y: Float) = (r.top + r.height() * y).toInt()
            ui.click(px(0.5f), py(0.25f)); Thread.sleep(700); shot("geser-dipilih")
            ui.swipe(px(0.5f), py(0.25f), px(0.7f), py(0.7f), 80); Thread.sleep(500)
            say("geser: ${layer(t.id).let { it.x to it.y }}"); shot("geser-selesai")
            // Terkunci: tidak boleh pindah
            edit(t.id) { it.copy(locked = true) }; Thread.sleep(500)
            val at = layer(t.id).let { it.x to it.y }
            ui.swipe(px(at.first), py(at.second), px(0.3f), py(0.3f), 60); Thread.sleep(500)
            say("terkunci: $at -> ${layer(t.id).let { it.x to it.y }}"); shot("geser-terkunci")
        }

        step("deck") {
            val t0 = SystemClock.elapsedRealtime()
            val deck = runBlocking(Dispatchers.Main) { cek.decks().import(Uri.fromFile(file("contoh.pptx"))) }
            say("deck $deck ${SystemClock.elapsedRealtime() - t0} ms")
            scene("Presentasi", LayerDefaults.video(SourceKind.Deck, deck.id, deck.name))
            Thread.sleep(1500); shot("deck-1")
            tap(str(R.string.deck_next)); tap(str(R.string.deck_next)); Thread.sleep(700)
            say("slide=${cek.decks().place(deck.id)}"); shot("deck-3")
            tap(str(R.string.deck_all)); Thread.sleep(5000); shot("deck-semua"); ui.pressBack(); Thread.sleep(700)
        }

        step("media") {
            main { cek.music().setTracks(listOf(MusicTrack(Uri.fromFile(file("video.mp4")).toString(), "Lagu uji"))) }
            val v = LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji")
            scene("Media", v, LayerDefaults.create(LayerType.Music, "Musik"))
            Thread.sleep(3000)
            say("media ${main { cek.engine().mediaStatus(v.id) }}"); shot("media")
            tap(str(R.string.media_pause)); Thread.sleep(700)
            say("dijeda ${main { cek.engine().mediaStatus(v.id) }}"); shot("media-jeda")
        }

        step("web") {
            val w = LayerDefaults.video(SourceKind.Web, "http://10.0.2.2:8123/uji.html", "Halaman uji")
            scene("Web", w)
            Thread.sleep(5000); shot("web")
            if (tap(str(R.string.web_control))) {
                Thread.sleep(2000); shot("web-kontrol")
                val b = area(0xFFFFB703.toInt())
                say("tombol di halaman=$b")
                if (b.width() > 0) { ui.click(b.centerX(), b.centerY()); Thread.sleep(1200); ui.click(b.centerX(), b.centerY()); Thread.sleep(1500); shot("web-diklik") }
                tap(str(R.string.web_scroll_down)); Thread.sleep(1200); shot("web-gulir")
                ui.pressBack(); Thread.sleep(800); shot("web-kembali")
            }
        }

        step("chroma") {
            val bg = color(0xFF1D4ED8.toInt())
            val base = LayerDefaults.create(LayerType.Image, "Hijau")
            val a = base.copy(id = "a", imagePath = file("hijau.jpg").path, x = 0.27f, y = 0.35f, scale = 1f)
            val b = base.copy(id = "b", imagePath = file("hijau.jpg").path, x = 0.73f, y = 0.35f, scale = 1f, chromaKey = true, keyColor = OverlayImages.cornerColor(file("hijau.jpg").path)!!)
            val c = base.copy(id = "c", imagePath = file("putih.png").path, x = 0.27f, y = 0.8f, scale = 0.8f)
            val d = base.copy(id = "d", imagePath = file("putih.png").path, x = 0.73f, y = 0.8f, scale = 0.8f, chromaKey = true, keyColor = Color.WHITE, keyOutside = true)
            scene("Chroma", bg, a, b, c, d)
            Thread.sleep(3000); shot("chroma")
        }

        step("zoom") {
            scene("Kamera", LayerDefaults.video(SourceKind.Camera, null, "Kamera HP"))
            Thread.sleep(4000)
            val cam = cek.camera()
            say("kamera ${cam.state.value.zoom} rentang ${cam.state.value.zoomRange}")
            main { cam.zoomTo(3f) }
            val track = StringBuilder()
            repeat(24) { track.append("%.2f ".format(cam.state.value.zoom)); Thread.sleep(100) }
            say("zoomTo 3x tiap 100 ms: $track")
            main { cam.zoomHold(-1) }; Thread.sleep(700); main { cam.zoomHold(0) }; Thread.sleep(500)
            say("ditahan mundur 0,7 dtk: ${cam.state.value.zoom}")
            tap(str(R.string.dock_tab_overlay)); shot("kamera")
            tap(str(R.string.bar_camera)); Thread.sleep(800); shot("kamera-panel")
            ui.pressBack()
        }

        step("call") { val lamaPro = pro(true)
            val id = args.getString("call") ?: return@step
            // Video bernada 440 Hz ikut tayang: tamu harus mendengarnya, dan suaranya sendiri tidak ikut kembali.
            scene("OPLCall", LayerDefaults.video(SourceKind.Call, id, "OPLCall"),
                LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji").copy(x = 0.7f, y = 0.8f, w = 0.4f, h = 0.4f * frame / (16f / 9f)))
            val live = until(90_000) { cek.calls().isLive(id) }
            say("call hidup=$live ${cek.calls().states.value}")
            until(20_000) { cek.calls().states.value[id]?.let { it.videoOn && it.width > 0 } == true }
            Thread.sleep(6000)
            say("call ${cek.calls().states.value} suara=${cek.mixer().state.value.channels[AudioChannel.Call]}")
            shot("call")
            var top = 0f; repeat(120) { Thread.sleep(50); top = maxOf(top, cek.mixer().level(AudioChannel.Call)) }
            say("suara tamu paling keras dalam 6 detik: $top; musik ${cek.mixer().level(AudioChannel.Music)}")
            // Pindah scene lalu kembali: panggilan tidak boleh putus
            val here = cek.overlay().document.value.activeScene.id
            scene("Jeda", color(0xFF222222.toInt())); Thread.sleep(3000)
            say("call di scene lain ${cek.calls().states.value}")
            main { cek.engine().transitionToScene(here) }; Thread.sleep(3500)
            say("call kembali ${cek.calls().states.value}"); shot("call-kembali")
            pro(false, lamaPro)
        }

        step("project") {
            val f = File(ctx.cacheDir, "uji.opl").apply { delete() }
            val p = cek.projects()
            val before = cek.overlay().document.value
            main { p.save(Uri.fromFile(f)) }
            until(60_000) { p.state.value is ProjectState.Done }
            say("simpan ${p.state.value} ${f.length()} byte: ${ZipFile(f).use { z -> z.entries().asSequence().map { it.name }.toList() }}"); shot("project-tersimpan")
            main { p.dismiss() }
            main { p.open(Uri.fromFile(f)) }
            until(30_000) { p.state.value !is ProjectState.Working && p.state.value != ProjectState.Idle }
            say("buka ${p.state.value}"); shot("project-tanya")
            tap(str(R.string.project_replace))
            until(60_000) { p.state.value is ProjectState.Done }
            val after = cek.overlay().document.value
            say("hasil ${p.state.value}; sebelum=${before.scenes.map { it.name to it.layers.size }} sesudah=${after.scenes.map { it.name to it.layers.size }} aktif=${before.activeScene.name}/${after.activeScene.name}")
            say("berkas " + after.scenes.flatMap { it.layers }.filter { it.mediaUri != null || it.imagePath != null }.joinToString { l -> val a = l.imagePath ?: l.mediaUri!!; "${l.name}=$a ada=${File(a.removePrefix("file://")).exists() || cek.decks().deck(a) != null}" })
            shot("project-dibuka")
            main { p.dismiss() }
            Thread.sleep(2500); shot("project-hasil")
            // File yang bukan project
            val bad = File(ctx.cacheDir, "bukan.opl").apply { writeText("halo") }
            main { p.open(Uri.fromFile(bad)) }; until(10_000) { p.state.value is ProjectState.Done }; say("file salah ${p.state.value}"); main { p.dismiss() }
        }

        step("lembar") {
            studio()
            tap(str(R.string.dock_tab_overlay)); shot("daftar-overlay")
            tap(str(R.string.dock_properties)); Thread.sleep(4500); shot("properti"); ui.pressBack(); Thread.sleep(700)
            tap(str(R.string.dock_add_source)); Thread.sleep(900); shot("tambah-input"); ui.pressBack(); Thread.sleep(700)
            tap(str(R.string.dock_tab_audio)); shot("audio"); tap(str(R.string.dock_tab_controls)); shot("kontrol")
            repeat(3) { ui.swipe(ui.displayWidth / 2, ui.displayHeight * 85 / 100, ui.displayWidth / 2, ui.displayHeight * 65 / 100, 30); Thread.sleep(700); shot("kontrol-${it + 2}") }
            tap(str(R.string.dock_expand)); Thread.sleep(900); shot("panel-besar"); tap(str(R.string.dock_minimize)); Thread.sleep(600)
        }

        step("layar") {
            fun props(vararg tabs: Int, name: String) {
                tap(str(R.string.dock_properties)); Thread.sleep(3500); shot("prop-$name")
                tabs.forEach { t -> tap(str(t)); Thread.sleep(900); shot("prop-$name-${str(t)}") }
                ui.pressBack(); Thread.sleep(900)
            }
            val logo = LayerDefaults.create(LayerType.Image, "Logo hijau").copy(imagePath = file("hijau.jpg").path, x = 0.5f, y = 0.4f, scale = 1f)
            scene("Properti", color(0xFF1D4ED8.toInt()), logo)
            tap(str(R.string.dock_tab_overlay)); tap("Logo hijau"); shot("baris-dipilih")
            tap(str(R.string.source_menu)); Thread.sleep(900); shot("menu-overlay")
            tap(str(R.string.menu_move_to_scene)); Thread.sleep(1200); shot("lembar-pindah"); ui.pressBack(); Thread.sleep(900)
            props(R.string.tab_position, R.string.tab_look, name = "gambar")
            // Tampilan gambar: gulir ke chroma key
            tap(str(R.string.dock_properties)); Thread.sleep(2500); tap(str(R.string.tab_look))
            repeat(2) { ui.swipe(ui.displayWidth / 2, ui.displayHeight * 85 / 100, ui.displayWidth / 2, ui.displayHeight * 50 / 100, 40); Thread.sleep(900); shot("prop-gambar-gulir-${it + 1}") }
            ui.pressBack(); Thread.sleep(900)
            scene("Properti NDI", LayerDefaults.video(SourceKind.Ndi, "PC-STUDIO (OBS)", "NDI"))
            tap(str(R.string.dock_tab_overlay)); props(name = "ndi")
            scene("Properti PPT", LayerDefaults.video(SourceKind.Deck, runBlocking(Dispatchers.Main) { cek.decks().import(Uri.fromFile(file("contoh.pptx"))) }.id, "Presentasi"))
            tap(str(R.string.dock_tab_overlay)); props(name = "deck")
            scene("Kosong"); tap(str(R.string.dock_tab_overlay)); shot("scene-kosong")
            // Layar subtitle dengan ElevenLabs
            runBlocking { cek.subtitle().update { it.copy(engine = com.yuklive.app.subtitle.SpeechEngineType.ElevenLabs) } }
            tap(str(R.string.dock_tab_controls))
            repeat(3) { ui.swipe(ui.displayWidth / 2, ui.displayHeight * 85 / 100, ui.displayWidth / 2, ui.displayHeight * 65 / 100, 30); Thread.sleep(500) }
            if (tap(str(R.string.screen_subtitle))) { Thread.sleep(2500); shot("subtitle-layar"); ui.pressBack(); Thread.sleep(1500) }
            runBlocking { cek.subtitle().update { it.copy(engine = com.yuklive.app.subtitle.SpeechEngineType.Android) } }
        }

        step("mendatar") {
            studio(); arah(false); shot("mendatar")
            tap(str(R.string.dock_tab_audio)); shot("mendatar-audio")
            tap(str(R.string.dock_tab_controls)); shot("mendatar-kontrol")
            tap(str(R.string.dock_tab_overlay))
            arah(true)
        }

        step("keduanya") { val lamaPro = pro(true)
            arah(false)
            runBlocking { cek.settings().update { it.copy(dualOutput = true) } }; Thread.sleep(3500)
            val v = LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji"); val t = LayerDefaults.create(LayerType.Text, "Judul").copy(text = "JUDUL 16:9", bgEnabled = true)
            scene("Dua", v, t); Thread.sleep(2500); shot("dua-mendatar")
            say("KEDUANYA perf=${cek.engine().perf.value}")
            tap(str(R.string.dock_tab_overlay)); shot("dua-daftar-utama")
            // Sentuh panggung 9:16 (paling kanan dari panggung), lalu kembali ke 16:9
            val r = area(0xFFFF00FF.toInt()); say("KEDUANYA layar=${ui.displayWidth}x${ui.displayHeight} $r")
            ui.click(ui.displayWidth * 50 / 100, ui.displayHeight * 45 / 100); Thread.sleep(900); shot("dua-sentuh"); ui.click(ui.displayWidth * 20 / 100, ui.displayHeight * 35 / 100); Thread.sleep(900); shot("dua-sentuh-utama")
            fun corner(): Boolean { val c = screen().getPixel(ui.displayWidth * 63 / 100, ui.displayHeight * 70 / 100); return Color.red(c) + Color.green(c) + Color.blue(c) > 120 }
            tap(str(R.string.dock_minimize)); val shut = SystemClock.elapsedRealtime(); say("KEDUANYA gambar penuh setelah panel ditutup: ${until(8000) { corner() }} ${SystemClock.elapsedRealtime() - shut} ms perf=${cek.engine().perf.value}"); Thread.sleep(1200); shot("dua-tutup-panel"); tap(str(R.string.dock_tab_overlay))
            tap(str(R.string.stage_big)); Thread.sleep(1500); shot("dua-besar"); tap(str(R.string.stage_normal))
            cpu("dua panggung")
            arah(true); Thread.sleep(2000); shot("dua-portrait")
            main { cek.engine().goLive(com.yuklive.app.core.destination.Destination(platform = com.yuklive.app.core.destination.Platform.CustomRtmp, name = "Uji", server = "rtmp://10.0.2.2:1935/live2", streamKey = "dua")) }
            say("KEDUANYA live=${until(30_000) { cek.engine().state.value.phase is com.yuklive.app.stream.StreamPhase.Live }}"); Thread.sleep(3000); shot("dua-live")
            main { cek.engine().endLive() }; Thread.sleep(2500); ui.pressBack(); Thread.sleep(800); studio()
            runBlocking { cek.settings().update { it.copy(dualOutput = false) } }
            arah(true)
            pro(false, lamaPro)
        }

        step("tema") {
            // Tema terang: ikon jam dan baterai harus hitam di kedua arah layar, putih di tema gelap.
            fun bars(name: String) { val b = screen(); var dark = 0; var light = 0; for (y in 0 until 60) for (x in 0 until b.width) { val c = b.getPixel(x, y); val l = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3; if (l < 70) dark++; if (l > 200) light++ }; say("BAR $name gelap=$dark terang=$light -> ikon ${if (dark < light) "HITAM di latar terang" else "PUTIH di latar gelap"} (sedikit=${minOf(dark, light)})") }
            studio(); scene("Tema", color(0xFF1D4ED8.toInt()), LayerDefaults.create(LayerType.Text, "Judul").copy(text = "JUDUL"))
            for (p in Palettes.All) { main { YukColors.choose(ctx, p) }; Thread.sleep(900); for (d in listOf(true, false)) { arah(d); shot("tema-${p.id}-${if (d) "tegak" else "mendatar"}"); bars("${p.id} ${if (d) "tegak" else "mendatar"}") } }
            // Beranda dan putaran bolak-balik di tema terang
            ui.pressBack(); Thread.sleep(1500); shot("tema-light-beranda"); bars("light beranda")
            tap(str(R.string.tab_studio)); Thread.sleep(3000); bars("light kembali ke Studio")
            ui.pressHome(); Thread.sleep(1500); ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(3000); bars("light setelah latar belakang")
            main { YukColors.choose(ctx, Palettes.Dark) }; arah(true)
        }

        step("mode") {
            // Mode kamera di tema terang: harus gelap, ikon sistem putih, tombol di sisi, gambar tidak tertutup.
            main { YukColors.choose(ctx, Palettes.Light) }
            ui.pressBack(); Thread.sleep(1500)
            repeat(3) { if (ui.findObject(By.text(any(str(R.string.camera_mode_title)))) == null) { ui.swipe(ui.displayWidth / 2, ui.displayHeight * 3 / 4, ui.displayWidth / 2, ui.displayHeight / 4, 30); Thread.sleep(700) } }
            tap(str(R.string.camera_mode_title)); Thread.sleep(6000); shot("mode-menunggu")
            val s = cek.phoneServer(); val f = s.javaClass.getDeclaredField("_state").apply { isAccessible = true }.get(s) as kotlinx.coroutines.flow.MutableStateFlow<com.yuklive.app.video.phone.PhoneCameraState>
            say("MODE ${f.value}")
            f.value = f.value.copy(studios = listOf("Honor X9b"), tally = com.yuklive.app.video.phone.Tally.Preview); Thread.sleep(600); shot("mode-preview")
            f.value = f.value.copy(tally = com.yuklive.app.video.phone.Tally.Live, slow = true, zoomRange = 1f..8f, zoom = 2.4f, torchAvailable = true, torch = true, name = "Kamera panggung kiri"); Thread.sleep(600); shot("mode-tayang")
            ui.findObject(By.desc(any(str(R.string.cam_zoom_in))))?.let { b -> val c = b.visibleBounds; ui.swipe(c.centerX(), c.centerY(), c.centerX(), c.centerY(), 200); say("MODE zoom ditahan: ${s.state.value.zoom}") }
            f.value = f.value.copy(tally = com.yuklive.app.video.phone.Tally.Off, studios = emptyList(), slow = false)
            f.value = f.value.copy(request = com.yuklive.app.video.phone.StudioRequest("x", "Honor X9b")); Thread.sleep(800); shot("mode-izin"); f.value = f.value.copy(request = null)
            ui.pressBack(); Thread.sleep(2500); shot("mode-kembali"); main { YukColors.choose(ctx, Palettes.Dark) }
            tap(str(R.string.tab_studio)); Thread.sleep(3500)
        }

        step("playlist") {
            arah(false); studio()
            fun track(f: File, video: Boolean) = com.yuklive.app.overlay.MediaTrack(uri = Uri.fromFile(f).toString(), name = f.name, video = video)
            val l = LayerDefaults.video(SourceKind.Playlist, "p1", "Playlist").copy(tracks = listOf(track(file("hijau.jpg"), false), track(file("video.mp4"), true), track(file("putih.png"), false)), slideSeconds = 4)
            scene("Daftar putar", l); Thread.sleep(2000)
            fun st() = main { cek.engine().mediaStatus(l.id) }
            repeat(14) { say("PLAYLIST ${it}: ${st()} perf=${cek.engine().perf.value.fps}"); if (it in listOf(0, 3, 6, 9)) shot("playlist-$it") else Thread.sleep(700); Thread.sleep(600) }
            main { cek.engine().jumpMedia(l.id, 2) }; Thread.sleep(1500); say("PLAYLIST lompat ke 3: ${st()}"); shot("playlist-lompat")
            tap(str(R.string.music_next)); Thread.sleep(1200); say("PLAYLIST berikutnya: ${st()}")
            tap(str(R.string.media_pause)); Thread.sleep(500); val a = st(); Thread.sleep(6000); say("PLAYLIST dijeda: $a -> ${st()}")
            tap(str(R.string.dock_tab_overlay)); tap(str(R.string.dock_properties)); Thread.sleep(3500); shot("playlist-properti")
            repeat(2) { ui.swipe(ui.displayWidth / 2, ui.displayHeight * 85 / 100, ui.displayWidth / 2, ui.displayHeight * 45 / 100, 40); Thread.sleep(700); shot("playlist-properti-${it + 2}") }; ui.pressBack(); Thread.sleep(800)
            // Pindah scene lalu kembali: lanjut dari tempat terakhir
            val b = st(); val here = cek.overlay().document.value.activeScene.id; scene("Selingan", color(0xFF222222.toInt())); Thread.sleep(1500); main { cek.engine().transitionToScene(here) }; Thread.sleep(2500); say("PLAYLIST setelah pindah scene: $b -> ${st()}")
        }

        step("radio") {
            arah(true); studio()
            val real = runCatching { runBlocking { cek.browser().search("", "ID", "") } }
            say("RADIO direktori: ${real.map { r -> "${r.size} stasiun: " + r.take(5).joinToString { "${it.name} ${it.codec} ${it.bitrate} ${it.url}" } }}")
            say("RADIO cari 'jazz' dunia: ${runCatching { runBlocking { cek.browser().search("", "", "jazz") } }.map { r -> r.take(4).joinToString { it.name + " " + it.country } }}")
            fun radio(url: String, name: String) = LayerDefaults.create(LayerType.Radio, name).copy(mediaUri = url, text = name)
            fun loud(ms: Long = 3000): Float { var top = 0f; val t = SystemClock.elapsedRealtime(); while (SystemClock.elapsedRealtime() - t < ms) { top = maxOf(top, cek.mixer().level(AudioChannel.Music)); Thread.sleep(50) }; return top }
            val r = radio("http://10.0.2.2:8123/radio.mp3", "Radio uji")
            scene("Radio", color(0xFF1D4ED8.toInt()), r)
            until(10_000) { cek.radio().states.value[r.mediaUri]?.status == com.yuklive.app.audio.radio.RadioStatus.Playing }; Thread.sleep(1500)
            say("RADIO lokal ${cek.radio().states.value} suara=${loud()}"); shot("radio")
            tap(str(R.string.media_pause)); Thread.sleep(800); say("RADIO dijeda ${cek.radio().states.value} suara=${loud(1500)}")
            tap(str(R.string.media_play)); Thread.sleep(3000); say("RADIO lagi ${cek.radio().states.value} suara=${loud()}")
            scene("Tanpa radio", color(0xFF222222.toInt())); Thread.sleep(1500); say("RADIO di scene lain ${cek.radio().states.value} suara=${loud(1500)}")
            real.getOrNull()?.take(3)?.forEach { s -> scene("Radio asli", color(0xFF1D4ED8.toInt()), radio(s.url, s.name)); val ok = until(15_000) { cek.radio().states.value[s.url]?.status == com.yuklive.app.audio.radio.RadioStatus.Playing }; Thread.sleep(1500); say("RADIO asli ${s.name}: main=$ok ${cek.radio().states.value} suara=${loud()}") }
            shot("radio-asli")
            tap(str(R.string.dock_tab_overlay)); tap(str(R.string.dock_add_source)); Thread.sleep(1200); tap(str(R.string.add_tab_audio)); Thread.sleep(700); shot("radio-tambah")
            tap(str(R.string.layer_radio)); Thread.sleep(6000); shot("radio-cari"); ui.pressBack(); Thread.sleep(1000); studio()
        }

        step("rekam") {
            // Rekaman ditulis langsung ke galeri; harus bisa dibuka dan tidak meninggalkan salinan.
            arah(false); studio(); scene("Rekam", LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji"), LayerDefaults.create(LayerType.Text, "Judul").copy(text = "REKAM")); Thread.sleep(2000)
            fun list(): List<String> { val out = ArrayList<String>(); ctx.contentResolver.query(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf("_id", "_display_name", "_size", "relative_path", "is_pending"), null, null, "_id DESC")?.use { c -> while (c.moveToNext()) { val u = android.content.ContentUris.withAppendedId(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(0)); val d = runCatching { android.media.MediaMetadataRetriever().run { setDataSource(ctx, u); val x = extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION) + "ms " + extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) + "x" + extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT); release(); x } }.getOrElse { it.toString() }; out += "${c.getString(1)} ${c.getLong(2)} ${c.getString(3)} pending=${c.getInt(4)} $d" } }; return out }
            main { cek.engine().toggleRecording() }; Thread.sleep(6000); shot("rekam-jalan"); main { cek.engine().toggleRecording() }; Thread.sleep(3500)
            say("REKAM galeri=${list().take(3)}"); shot("rekam-selesai")
            runBlocking { cek.settings().update { it.copy(cleanRecord = true) } }; Thread.sleep(3000); main { cek.engine().toggleRecording() }; Thread.sleep(5000); main { cek.engine().toggleRecording() }; Thread.sleep(3500); say("REKAM dengan versi bersih=${list().take(3)}"); runBlocking { cek.settings().update { it.copy(cleanRecord = false) } }
            say("REKAM sisa di folder aplikasi=${File(ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES), "OPhoneLive").listFiles()?.map { it.name to it.length() }}")
            // Folder pilihan lewat pemilih sistem
            arah(true); studio(); ui.pressBack(); Thread.sleep(1500); tap(str(R.string.tab_settings)); Thread.sleep(1500)
            seek(str(R.string.settings_recording_folder)); shot("rekam-baris-folder")
            tap(str(R.string.settings_recording_folder)); Thread.sleep(3500); shot("rekam-pilih-folder")
            ui.findObject(By.text(java.util.regex.Pattern.compile("(?i)(use this folder|gunakan folder ini)")))?.click(); Thread.sleep(2000); ui.findObject(By.text(java.util.regex.Pattern.compile("(?i)(allow|izinkan)")))?.click(); Thread.sleep(2500)
            say("REKAM folder=${cek.recordings().folder.value} label=${cek.recordings().label()}"); shot("rekam-folder-dipilih")
            tap(str(R.string.tab_studio)); Thread.sleep(3500); main { cek.engine().toggleRecording() }; Thread.sleep(5000); main { cek.engine().toggleRecording() }; Thread.sleep(3500)
            val pohon = cek.recordings().folder.value?.let(Uri::parse)
            if (pohon != null) { val isi = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(pohon, android.provider.DocumentsContract.getTreeDocumentId(pohon)); val out = ArrayList<String>()
                ctx.contentResolver.query(isi, arrayOf("document_id", "_display_name", "_size"), null, null, null)?.use { c -> while (c.moveToNext()) { val u = android.provider.DocumentsContract.buildDocumentUriUsingTree(pohon, c.getString(0)); val ms = runCatching { android.media.MediaMetadataRetriever().run { setDataSource(ctx, u); extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION) } }.getOrNull(); out.add("${c.getString(1)} ${c.getLong(2)} byte ${ms}ms") } }
                say("REKAM isi folder pilihan=$out") }
            say("REKAM galeri setelahnya=${list().take(2)}"); main { cek.recordings().useDefault() }
        }

        step("teshp") {
            arah(true); studio(); scene("Tes", LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji"))
            ctx.getSharedPreferences("device_test", Context.MODE_PRIVATE).edit().clear().apply()
            runBlocking { val d = com.yuklive.app.core.destination.Destination(platform = com.yuklive.app.core.destination.Platform.CustomRtmp, name = "Uji", server = "rtmp://10.0.2.2:1935/live2", streamKey = "teshp"); cek.tujuan().save(d); cek.tujuan().select(d.id) }; Thread.sleep(800)
            say("TES perlu=${cek.tester().due()}")
            tap(str(R.string.action_go_live)); Thread.sleep(700); shot("tes-mulai"); Thread.sleep(2500); shot("tes-jalan")
            until(40_000) { ui.findObject(By.text(any(str(R.string.test_go)))) != null || ui.findObject(By.text(any(str(R.string.test_apply_go)))) != null }
            say("TES hasil=${cek.tester().report.value}"); shot("tes-hasil")
            (ui.findObject(By.text(any(str(R.string.test_apply_go)))) ?: ui.findObject(By.text(any(str(R.string.test_go)))))?.click()
            say("TES live=${until(40_000) { cek.engine().state.value.phase is com.yuklive.app.stream.StreamPhase.Live }} setelan=${cek.engine().state.value.settings.let { "${it.resolution} ${it.fps} ${it.videoBitrateKbps} ${it.recordBitrateKbps}" }}"); Thread.sleep(2500); shot("tes-live")
            main { cek.engine().endLive() }; Thread.sleep(2500); ui.pressBack(); Thread.sleep(800); studio(); say("TES berikutnya perlu=${cek.tester().due()}")
            runBlocking { cek.settings().update { com.yuklive.app.core.settings.StreamSettings(orientation = it.orientation) } }
            arah(false); studio(); main { cek.tester().noteTrouble() }; say("TES setelah tersendat perlu=${cek.tester().due()} lokal=${cek.tester().due(true)}")
            runBlocking { val d = com.yuklive.app.core.destination.Destination(platform = com.yuklive.app.core.destination.Platform.YouTube, name = "YouTube uji", server = "rtmp://a.rtmp.youtube.com/live2", streamKey = "uji-uji-uji-uji"); cek.tujuan().save(d); cek.tujuan().select(d.id) }; Thread.sleep(800)
            (cek.tester().javaClass.getDeclaredField("_report").apply { isAccessible = true }.get(cek.tester()) as kotlinx.coroutines.flow.MutableStateFlow<*>).let { @Suppress("UNCHECKED_CAST") (it as kotlinx.coroutines.flow.MutableStateFlow<com.yuklive.app.core.device.DeviceReport?>).value = null }
            tap(str(R.string.action_go_live)); Thread.sleep(3000); shot("tes-mendatar-jalan"); until(20_000) { ui.findObject(By.text(any(str(R.string.test_go)))) != null || ui.findObject(By.text(any(str(R.string.test_apply_go)))) != null }; shot("tes-mendatar-hasil"); ui.pressBack(); Thread.sleep(1000); studio()
        }

        step("aiserver") {
            // Server AI sungguhan di komputer penguji, dengan provider tiruan. Kunci lisensinya dibuat di sini dan hanya hidup selama uji.
            val lm = cek.license(); val base = com.yuklive.app.ai.AI_SERVER; var cookie = ""
            fun http(path: String, body: String?): Pair<Int, String> { val c = java.net.URL(base + path).openConnection() as java.net.HttpURLConnection; c.setRequestProperty("X-OPL-Admin", "1"); if (cookie.isNotEmpty()) c.setRequestProperty("Cookie", cookie)
                if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
                val code = c.responseCode; c.getHeaderField("Set-Cookie")?.let { cookie = it.substringBefore(';') }; return code to ((if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() } ?: "") }
            fun plans(credits: Int, minutes: Int) = http("/admin/api/config", """{"plans":{"1":{"credits":$credits,"minutes":$minutes},"2":{"credits":60,"minutes":120},"3":{"credits":500,"minutes":600}}}""")
            // Paket Gratis: AI di HP terbuka, AI internet ditawarkan sebagai PRO, dan subtitle tetap jalan dengan mesin gratis.
            arah(true); studio(); scene("Gratis", LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji").copy(cutout = com.yuklive.app.stream.gl.Cutout.Blur), LayerDefaults.create(LayerType.Subtitle, "Subtitle live")); Thread.sleep(3500); say("AIS gratis ${lm.state.value}")
            main { cek.mixer().setNoiseMode(false, true) }; Thread.sleep(600); say("AIS gratis peredam AI=${cek.mixer().state.value.noiseAi} bawaan=${cek.mixer().state.value.noiseSuppression}")
            runBlocking { cek.subtitle().update { it.copy(engine = com.yuklive.app.subtitle.SpeechEngineType.ElevenLabs, enabled = true) } }; Thread.sleep(2500); say("AIS gratis subtitle ${cek.speech().recognizer.value}")
            fresh(); tap("AI"); Thread.sleep(1200); shot("gratis-panel-ai"); tap(str(R.string.ai_tab_title)); Thread.sleep(900); shot("gratis-judul"); say("AIS gratis tab kredit=${ui.findObject(By.text(any(str(R.string.builtin_credits)))) != null}"); ui.pressBack(); Thread.sleep(900)
            runBlocking { cek.subtitle().update { it.copy(enabled = false) } }
            studio(); ui.pressBack(); Thread.sleep(1500); tap(str(R.string.tab_settings)); Thread.sleep(1500)
            fun cari(text: String) { repeat(24) { fresh(); if (ui.findObject(By.text(any(text))) != null) return; ui.swipe(ui.displayWidth / 2, ui.displayHeight * 6 / 10, ui.displayWidth / 2, ui.displayHeight * 4 / 10, 25); Thread.sleep(500) } }
            cari(str(R.string.builtin_credits)); cari(str(R.string.pro_see_plans)); ui.swipe(ui.displayWidth / 2, ui.displayHeight * 7 / 10, ui.displayWidth / 2, ui.displayHeight * 5 / 10, 40); Thread.sleep(700); shot("ai-gratis"); say("AIS penjualan ${lm.state.value}");
            val vectorPub = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAExiNtm/8IMCaOtpESt8qgEKA2VJ1mFmLqYehJ5ffti/i4+2FgJk61QdEtCe3Ypd2jFA5c+3Ks4wEsBjNW2NoGjw=="
            val keys = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }.generateKeyPair()
            lm.javaClass.getDeclaredField("key").apply { isAccessible = true }.set(lm, keys.public); main { lm.refresh() }; Thread.sleep(1200); shot("ai-tanpa-lisensi")
            say("AIS masuk ${http("/admin/api/login", """{"password":"kata-sandi-uji"}""")} kunci ${http("/admin/api/config", """{"publicKey":"${android.util.Base64.encodeToString(keys.public.encoded, 2)}"}""")} kuota ${plans(3, 1)}")
            val today = java.util.concurrent.TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis())
            val lic = com.yuklive.app.core.license.LicenseCode(com.yuklive.app.core.license.Plan.Month, com.yuklive.app.core.license.DeviceCode.parse("OPL-ABCD-EFGH-1234")!!, today, 30, voucher = true)
            val der = java.security.Signature.getInstance("SHA256withECDSA").run { initSign(keys.private); update(lic.payload()); sign() }
            fun num(at: Int): Pair<ByteArray, Int> { val n = der[at + 1].toInt(); val v = java.math.BigInteger(1, der.copyOfRange(at + 2, at + 2 + n)).toByteArray().dropWhile { it == 0.toByte() }.toByteArray(); return ByteArray(32 - v.size) + v to at + 2 + n }
            val (r, nx) = num(2); val code = com.yuklive.app.core.license.LicenseCode.write(lic.payload(), r + num(nx).first)
            fun tukar(c: String) = runBlocking { lm.redeem(c) }
            say("AIS catat ${http("/admin/api/voucher", """{"codes":["$code"],"name":"Uji"}""")}")
            http("/admin/api/config", """{"publicKey":"$vectorPub"}"""); say("AIS tukar saat kunci server salah ${tukar(code)}"); http("/admin/api/config", """{"publicKey":"${android.util.Base64.encodeToString(keys.public.encoded, 2)}"}""")
            say("AIS HP lain dulu ${http("/v1/redeem", """{"code":"$code","device":"OPL-ZZZZ-0000-ABCD"}""")}"); say("AIS tukar saat dipakai HP lain ${tukar(code)}")
            val vid = org.json.JSONObject(http("/admin/api/state", null).second).getJSONArray("vouchers").getJSONObject(0).getString("id")
            say("AIS lepas ${http("/admin/api/voucher", """{"id":"$vid","do":"release"}""")}"); say("AIS tukar ${tukar("Terima kasih!\n$code")} ${lm.state.value}"); say("AIS tukar lagi ${tukar(code)}"); Thread.sleep(2500); shot("ai-kuota")
            // Dibuka lagi tanpa internet: masih PRO dari catatan di HP.
            say("AIS dibaca ulang ${com.yuklive.app.core.license.LicenseManager(ctx.applicationContext, lm.prices).let { x -> x.javaClass.getDeclaredField("key").apply { isAccessible = true }.set(x, keys.public); main { x.refresh() }; x.state.value }}")
            say("AIS kuota ${cek.builtIn().state.value}")
            tap(str(R.string.builtin_top_up)); Thread.sleep(900); cari(str(R.string.builtin_custom)); tap(str(R.string.builtin_custom)); cari(str(R.string.builtin_top_up_hint)); ui.findObjects(By.clazz("android.widget.EditText")).firstOrNull()?.setText("150"); Thread.sleep(900); shot("ai-isi-ulang")
            repeat(4) { i -> say("AIS judul ${i + 1}: " + runCatching { runBlocking { cek.builtIn().ask(com.yuklive.app.ai.AiTasks.titles("uji", emptyList())) } }.fold({ it }, { "${(it as? com.yuklive.app.ai.AiException)?.problem} $it" })) }
            say("AIS bonus ${http("/admin/api/buyer", """{"device":"${lm.state.value.device}","credits":5,"name":"Uji"}""")}"); cek.builtIn().refresh(); Thread.sleep(1500); say("AIS kuota ${cek.builtIn().state.value.quota}"); shot("ai-setelah-bonus")
            http("/admin/api/config", """{"prices":{"1":{"rupiah":19000,"usd":1.29,"was":29000},"2":{"rupiah":199000,"usd":12.99},"3":{"rupiah":399000,"usd":24.99}}}""")
            repeat(12) { ui.swipe(ui.displayWidth / 2, ui.displayHeight * 3 / 10, ui.displayWidth / 2, ui.displayHeight * 8 / 10, 12) }; Thread.sleep(700); fresh(); tap(str(R.string.license_row).format("PRO 1 Bulan")); Thread.sleep(2500); shot("harga-promo"); fresh(); tap("Telegram"); Thread.sleep(4000); shot("beli-telegram"); say("AIS telegram membuka ${ui.currentPackageName}")
            if (ui.currentPackageName != ctx.packageName) { ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(2500) }; shot("setelah-telegram")
            say("AIS harga ${lm.prices.prices.value}"); ui.pressBack(); Thread.sleep(1200)
            // Subtitle bawaan: 60 detik, lalu harus pindah ke mesin gratis tanpa mati.
            main { cek.mixer().setNoiseMode(false, true) }; Thread.sleep(500); say("AIS pro peredam AI=${cek.mixer().state.value.noiseAi}"); main { cek.mixer().setNoiseMode(false, false) }
            studio(); fresh(); tap("AI"); Thread.sleep(1500); shot("pro-panel-ai"); tap(str(R.string.builtin_credits)); Thread.sleep(900); shot("pro-kredit"); ui.pressBack(); Thread.sleep(900)
            studio(); scene("AI subtitle", LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji"), LayerDefaults.create(LayerType.Subtitle, "Subtitle live"))
            Thread.sleep(1500); runBlocking { cek.subtitle().update { it.copy(engine = com.yuklive.app.subtitle.SpeechEngineType.ElevenLabs, enabled = true) } }
            until(15_000) { cek.speech().transcriptCount.value >= 1 }; say("AIS tampil='${cek.speech().frame().words.joinToString(" ") { it.text }}' ${cek.speech().recognizer.value}"); shot("ai-subtitle")
            until(100_000) { cek.speech().recognizer.value.backup != null }; Thread.sleep(1500); say("AIS habis: ${cek.speech().recognizer.value}"); shot("ai-subtitle-habis"); ui.pressBack(); Thread.sleep(1500); tap(str(R.string.tab_settings)); Thread.sleep(1200); cari(str(R.string.screen_subtitle)); tap(str(R.string.screen_subtitle)); Thread.sleep(2500); shot("ai-layar-subtitle"); say("AIS layar subtitle ${cek.speech().recognizer.value}"); ui.pressBack(); Thread.sleep(900); studio()
            // Diisi ulang dan dinyalakan lagi: kembali ke ElevenLabs. Lalu akun penjual bermasalah.
            http("/admin/api/buyer", """{"device":"${lm.state.value.device}","minutes":60}"""); runBlocking { cek.subtitle().update { it.copy(enabled = false) } }; Thread.sleep(800); val had = cek.speech().transcriptCount.value
            runBlocking { cek.subtitle().update { it.copy(enabled = true) } }; until(15_000) { cek.speech().transcriptCount.value > had }; say("AIS diisi lagi: ${cek.speech().recognizer.value} baris $had -> ${cek.speech().transcriptCount.value}")
            http("/uji/mode?x=down", null); runBlocking { cek.subtitle().update { it.copy(enabled = false) } }; Thread.sleep(800); runBlocking { cek.subtitle().update { it.copy(enabled = true) } }
            until(20_000) { cek.speech().recognizer.value.backup != null }; say("AIS provider mati: ${cek.speech().recognizer.value}")
            say("AIS judul saat mati: " + runCatching { runBlocking { cek.builtIn().ask(com.yuklive.app.ai.AiTasks.titles("uji", emptyList())) } }.exceptionOrNull())
            cek.builtIn().refresh(); Thread.sleep(1200); say("AIS kuota akhir ${cek.builtIn().state.value.quota}"); say("AIS penjual ${http("/admin/api/state", null)}")
            ui.pressBack(); Thread.sleep(1200); http("/uji/mode?x=", null)
            // Penjual melepas HP ini: PRO-nya berakhir begitu aplikasi bertanya lagi, lalu bisa ditukarkan lagi.
            http("/admin/api/voucher", """{"id":"$vid","do":"release"}"""); cek.builtIn().refresh(); until(8_000) { !lm.state.value.pro }; say("AIS setelah dilepas ${lm.state.value}")
            say("AIS tukar kembali ${tukar(code)} ${lm.state.value.lastDay}")
            // Cek pembaruan
            studio(); ui.pressBack(); Thread.sleep(1500); tap(str(R.string.tab_settings)); Thread.sleep(1200); cari(str(R.string.update_check)); tap(str(R.string.update_check)); Thread.sleep(2500); shot("cek-kosong")
            val put = java.net.URL("$base/admin/api/apk").openConnection() as java.net.HttpURLConnection; put.setRequestProperty("X-OPL-Admin", "1"); put.setRequestProperty("Cookie", cookie); put.requestMethod = "POST"; put.doOutput = true; put.outputStream.use { it.write(file("baru.apk").readBytes()) }; say("AIS unggah ${put.responseCode}")
            http("/admin/api/apk/notes", """{"notes":"- Baris satu\n- Baris dua"}"""); tap(str(R.string.update_check)); Thread.sleep(2500); ui.swipe(ui.displayWidth / 2, ui.displayHeight * 7 / 10, ui.displayWidth / 2, ui.displayHeight * 5 / 10, 40); Thread.sleep(700); shot("cek-ada"); studio()
            runBlocking { cek.subtitle().update { it.copy(engine = com.yuklive.app.subtitle.SpeechEngineType.Android, enabled = false) } }
        }

        step("capture") {
            // Emulator tidak punya USB: keadaannya diisi sendiri untuk melihat layarnya.
            arah(true); val u = cek.uvc(); say("UVC awal ${u.state.value}\n${main { u.report() }}")
            @Suppress("UNCHECKED_CAST") val st = u.javaClass.getDeclaredField("_state").apply { isAccessible = true }.get(u) as kotlinx.coroutines.flow.MutableStateFlow<com.yuklive.app.video.UvcState>
            val l = LayerDefaults.video(SourceKind.Usb, null, "Capture card"); scene("Capture", l); val old = st.value
            main { cek.engine() }; tap(str(R.string.dock_tab_overlay)); tap(str(R.string.dock_properties)); Thread.sleep(1500); shot("capture-kosong")
            val list = listOf(com.yuklive.app.video.UvcFormat(1920, 1080, 30, true), com.yuklive.app.video.UvcFormat(1280, 720, 30, true), com.yuklive.app.video.UvcFormat(640, 480, 30, false))
            st.value = old.copy(status = com.yuklive.app.video.UvcStatus.Ready, deviceName = "USB3.0 HD VIDEO", formats = list, selected = list[1], attempt = 2, attempts = 5, devices = listOf(com.yuklive.app.video.UvcDevice(1, "USB3.0 HD VIDEO"), com.yuklive.app.video.UvcDevice(2, "Webcam")), device = 1, systemSupported = true)
            Thread.sleep(700); shot("capture-properti")
            if (!tap(str(R.string.settings_advanced))) { ui.pressBack() }; Thread.sleep(700); shot("capture-lanjutan"); ui.swipe(ui.displayWidth / 2, ui.displayHeight * 9 / 10, ui.displayWidth / 2, ui.displayHeight * 4 / 10, 40); Thread.sleep(700); shot("capture-lanjutan-2")
            st.value = old; ui.pressBack(); Thread.sleep(800)
        }

        step("usb") {
            // Capture card tiruan: pustaka USB-nya diganti, jadi yang diuji adalah urutan percobaan dan pemulihannya.
            fun card(product: String, id: Int): android.hardware.usb.UsbDevice = listOf(true, false).firstNotNullOf { first -> runCatching { val p = android.os.Parcel.obtain(); p.writeString("/dev/bus/usb/001/00$id"); listOf(0x534d, 0x2100 + id, 239, 2, 1).forEach(p::writeInt); p.writeString("Uji"); p.writeString(product); p.writeString("1.0"); if (first) p.writeStrongBinder(android.os.Binder()); p.writeInt(0); if (!first) p.writeStrongBinder(android.os.Binder()); repeat(5) { p.writeInt(0) }; p.setDataPosition(0); android.hardware.usb.UsbDevice.CREATOR.createFromParcel(p) }.onFailure { say("kartu $first $it") }.getOrNull() }
            fun size(w: Int, h: Int, mjpeg: Boolean, vararg fps: Int) = com.serenegiant.usb.Size(if (mjpeg) 7 else 5, w, h, fps.max(), fps.toList())
            val sizes = listOf(size(1920, 1080, true, 30, 60), size(1280, 720, true, 30, 60), size(640, 480, true, 30), size(1920, 1080, false, 5), size(640, 480, false, 30))
            val hand = android.os.Handler(android.os.Looper.getMainLooper())
            class Fake { var works: (com.serenegiant.usb.Size, Int) -> Boolean = { _, _ -> true }; var refuse: (com.serenegiant.usb.Size) -> Boolean = { false }; var busy = false; val log = StringBuilder(); var opens = 0
                var cb: com.herohan.uvcapp.ICameraHelper.StateCallback? = null; var frame: com.serenegiant.usb.IFrameCallback? = null; var now: com.serenegiant.usb.Size? = null; var dev: android.hardware.usb.UsbDevice? = null; var open = false; var playing = false; var quirk = 0
                val tick = object : Runnable { override fun run() { if (open && playing && works(now!!, quirk)) frame?.onFrame(java.nio.ByteBuffer.allocate(1)); hand.postDelayed(this, 33) } }
                fun shut() { if (!open) return; open = false; playing = false; val d = dev!!; hand.postDelayed({ cb!!.onCameraClose(d); cb!!.onDeviceClose(d) }, 60) }
                val proxy = java.lang.reflect.Proxy.newProxyInstance(ctx.classLoader, arrayOf(com.herohan.uvcapp.ICameraHelper::class.java)) { _, m, a ->
                    when (m.name) {
                        "selectDevice" -> { dev = a!![0] as android.hardware.usb.UsbDevice; opens++; hand.postDelayed({ cb!!.onDeviceOpen(dev!!, true) }, 40) }
                        "openCamera" -> { quirk = (a!![0] as com.serenegiant.usb.UVCParam).quirks; if (busy) hand.postDelayed({ cb!!.onError(dev!!, com.herohan.uvcapp.CameraException::class.java.getDeclaredConstructor(Int::class.java, String::class.java).apply { isAccessible = true }.newInstance(2, "sibuk")) }, 40) else hand.postDelayed({ open = true; cb!!.onCameraOpen(dev!!) }, 40) }
                        "setPreviewSize" -> { now = a!![0] as com.serenegiant.usb.Size; log.append("${now!!.width}${if (now!!.type == 7) "M" else "Y"}${now!!.fps}/$quirk "); if (refuse(now!!)) shut() }
                        "setFrameCallback" -> frame = a!![0] as com.serenegiant.usb.IFrameCallback?
                        "startPreview" -> playing = open
                        "stopPreview" -> playing = false
                        "closeCamera" -> shut()
                        "getSupportedSizeList" -> return@newProxyInstance sizes.map { it.clone() }
                    }
                    if (m.returnType == java.lang.Boolean.TYPE) false else null
                } as com.herohan.uvcapp.ICameraHelper }
            fun run(name: String, f: Fake, ms: Long, again: Boolean = false, then: (com.yuklive.app.video.UvcVideoSource, Fake) -> Unit = { _, _ -> }) {
                if (!again) ctx.getSharedPreferences("uvc_input", 0).edit().clear().commit()
                val u = main { com.yuklive.app.video.UvcVideoSource(ctx.applicationContext) }; val c = u.javaClass
                fun field(n: String) = c.getDeclaredField(n).apply { isAccessible = true }
                fun call(n: String, vararg a: Any) { val m = c.declaredMethods.first { it.name == n && it.parameterCount == a.size }; m.isAccessible = true; m.invoke(u, *a) }
                f.cb = field("callback").get(u) as com.herohan.uvcapp.ICameraHelper.StateCallback
                val d = card("Kartu uji", 5); val t0 = SystemClock.elapsedRealtime()
                main { field("helper").set(u, f.proxy); hand.post(f.tick); call("watch"); call("use", d); field("turn").let { x -> x.setInt(u, x.getInt(u) + 1) }; call("select") }
                until(ms) { u.state.value.receiving || u.state.value.problem == com.yuklive.app.video.UvcProblem.NoPicture || (u.state.value.status == com.yuklive.app.video.UvcStatus.Error && u.state.value.problem != com.yuklive.app.video.UvcProblem.Denied) }
                fun line(x: String) = u.state.value.let { say("KARTU $name $x: ${it.status} terima=${it.receiving} masalah=${it.problem} pilih=${it.selected?.key} siap=${u.isReady} buka=${f.opens} dicoba=${f.log} ${SystemClock.elapsedRealtime() - t0} ms") }
                line("hasil"); then(u, f); line("akhir"); hand.removeCallbacks(f.tick); main { f.cb!!.onDetach(d) }; say("KARTU $name dicabut ${u.state.value.status} siap=${u.isReady}")
            }
            run("sehat", Fake(), 15_000)
            run("hanya 720p", Fake().apply { works = { s, _ -> s.width <= 1280 } }, 30_000)
            run("hanya 720p, colok lagi", Fake().apply { works = { s, _ -> s.width <= 1280 } }, 30_000, again = true)
            run("1080p ditolak pustaka", Fake().apply { refuse = { it.width > 1280 } }, 30_000)
            run("hanya YUYV dengan bandwidth dihitung", Fake().apply { works = { s, q -> s.type == 5 && s.width == 640 && q != 0 } }, 60_000)
            run("dipakai aplikasi lain", Fake().apply { busy = true }, 30_000)
            var on = false; run("HDMI mati lalu nyala", Fake().apply { works = { _, _ -> on } }, 60_000) { u, _ -> Thread.sleep(3000); on = true; until(15_000) { u.state.value.receiving }; Thread.sleep(1500); say("KARTU laju ${u.frameRate.value}") }
            var ok = true; run("berhenti di tengah", Fake().apply { works = { _, _ -> ok } }, 15_000) { u, f -> Thread.sleep(1500); ok = false; Thread.sleep(4000); say("KARTU sebelum pulih terima=${u.state.value.receiving}"); until(12_000) { f.opens > 1 }; ok = true; until(15_000) { u.state.value.receiving } }
            run("pilih format sendiri", Fake(), 15_000) { u, _ -> main { u.selectFormat(u.state.value.formats.first { it.width == 640 && it.mjpeg }) }; Thread.sleep(2500) }
            ctx.getSharedPreferences("uvc_input", 0).edit().clear().commit()
        }

        step("tampilan") {
            val pink = 0xFFE91E63.toInt()
            for (p in listOf(true, false)) { arah(p); studio(); scene("Meter", color(pink)); Thread.sleep(2500); val r = area(pink); say("METER potret=$p gambar=$r"); shot("meter-$p") }
            // Panel ditarik: meternya tetap setinggi gambar.
            arah(true); studio(); Thread.sleep(1000); tap(str(R.string.dock_tab_controls)); val r = area(pink); ui.swipe(ui.displayWidth / 2, ui.displayHeight * 62 / 100, ui.displayWidth / 2, ui.displayHeight * 85 / 100, 40); Thread.sleep(1200); say("METER ditarik $r -> ${area(pink)}"); shot("meter-ditarik")
            // Scene yang sama ditayangkan lagi: gambarnya tidak boleh berkedip.
            val lm = cek.license(); @Suppress("UNCHECKED_CAST") val f = lm.javaClass.getDeclaredField("_state").apply { isAccessible = true }.get(lm) as kotlinx.coroutines.flow.MutableStateFlow<com.yuklive.app.core.license.LicenseState>; val old = f.value
            f.value = old.copy(plan = com.yuklive.app.core.license.Plan.Year, lastDay = 21_180); arah(false); studio(); val id = scene("Sama", color(pink)); main { cek.engine().setStudioMode(true) }; Thread.sleep(2500)
            fun low(act: () -> Unit): Int { val z = area(pink); val base = count(z, pink); var m = base; main(act); val end = SystemClock.elapsedRealtime() + 1800; while (SystemClock.elapsedRealtime() < end) m = minOf(m, count(z, pink)); return m * 100 / maxOf(1, base) }
            say("ULANG scene sama tinggal ${low { cek.engine().transitionToScene(id) }}%"); edit(cek.overlay().document.value.activeScene.layers.first().id) { it.copy(name = "Diubah") }; Thread.sleep(500)
            say("ULANG scene diedit tinggal ${low { cek.engine().transitionToScene(id) }}%"); main { cek.engine().setStudioMode(false) }; Thread.sleep(800)
            tap(str(R.string.multiview_title)); Thread.sleep(2500); shot("multiview"); tap(str(R.string.multiview_title)); Thread.sleep(1200); f.value = old
            for (light in listOf(true, false)) { main { YukColors.choose(ctx, if (light) Palettes.Light else Palettes.Dark) }; arah(true); studio(); ui.pressBack(); Thread.sleep(1500); if (light) shot("terang-beranda"); if (!tap(str(R.string.camera_mode_title))) { seek(str(R.string.camera_mode_title)); tap(str(R.string.camera_mode_title)) }; Thread.sleep(5000); shot("mode-kamera-terang=$light"); ui.pressBack(); Thread.sleep(2500) }
            studio(); ui.pressBack(); Thread.sleep(1500); tap(str(R.string.destinations_add_title)); Thread.sleep(1500); shot("tujuan"); ui.pressBack(); Thread.sleep(700); ui.pressBack(); Thread.sleep(700); studio()
        }

        step("lisensi") {
            arah(true); studio(); ui.pressBack(); Thread.sleep(1500); tap(str(R.string.tab_settings)); Thread.sleep(1500); shot("lisensi-baris")
            say("LISENSI ${cek.license().state.value}")
            tap(str(R.string.license_row_hint)); Thread.sleep(1500); shot("lisensi-1"); ui.swipe(ui.displayWidth / 2, ui.displayHeight * 8 / 10, ui.displayWidth / 2, ui.displayHeight * 2 / 10, 40); Thread.sleep(900); shot("lisensi-2"); ui.swipe(ui.displayWidth / 2, ui.displayHeight * 8 / 10, ui.displayWidth / 2, ui.displayHeight * 2 / 10, 40); Thread.sleep(900); shot("lisensi-3")
            repeat(3) { ui.swipe(ui.displayWidth / 2, ui.displayHeight * 3 / 10, ui.displayWidth / 2, ui.displayHeight * 9 / 10, 30); Thread.sleep(400) }
            tap(str(R.string.license_redeem)); Thread.sleep(1200); shot("tukar-kosong"); ui.findObject(By.clazz("android.widget.EditText"))?.setText("OPL1-ABCDE"); Thread.sleep(500); tap(str(R.string.redeem_activate)); Thread.sleep(700); shot("tukar-salah"); ui.pressBack(); Thread.sleep(500); ui.pressBack(); Thread.sleep(900)
            main { YukColors.choose(ctx, Palettes.Light) }; Thread.sleep(700); shot("lisensi-terang"); main { YukColors.choose(ctx, Palettes.Dark) }
            // Penjualan sudah dibuka dan HP ini masih Gratis: fitur PRO menawarkan lisensi, setelan PRO dibatasi.
            val lm = cek.license(); val f = lm.javaClass.getDeclaredField("_state").apply { isAccessible = true }.get(lm) as kotlinx.coroutines.flow.MutableStateFlow<com.yuklive.app.core.license.LicenseState>
            val old = f.value; f.value = old.copy(open = false); runBlocking { cek.settings().update { it.copy(dualOutput = true, cleanRecord = true) } }; Thread.sleep(1500)
            say("LISENSI gratis: dual=${cek.engine().state.value.settings.dualOutput} bersih=${cek.engine().state.value.settings.cleanRecord}")
            repeat(3) { if (ui.findObject(By.text(any(str(R.string.tab_studio)))) == null) { ui.pressBack(); Thread.sleep(900) } }
            tap(str(R.string.tab_studio)); Thread.sleep(3500); tap(str(R.string.multiview_title)); Thread.sleep(1200); shot("lisensi-tawaran"); tap(str(R.string.pro_see_plans)); Thread.sleep(1500); shot("lisensi-dari-tawaran"); ui.pressBack(); Thread.sleep(1500)
            f.value = old.copy(open = false, plan = com.yuklive.app.core.license.Plan.Year, lastDay = 21_180); Thread.sleep(1500); say("LISENSI pro: dual=${cek.engine().state.value.settings.dualOutput} bersih=${cek.engine().state.value.settings.cleanRecord}")
            f.value = old; runBlocking { cek.settings().update { it.copy(dualOutput = false, cleanRecord = false) } }; studio()
        }

        step("lepas") {
            // Layer dipilih, lalu ruang kosong ditekan: pilihannya harus lepas.
            arah(false); studio(); val pink = 0xFFFF00FF.toInt(); scene("Lepas ukur", color(pink)); Thread.sleep(1500); val r = area(pink)
            fun at(x: Float, y: Float) = ui.click((r.left + r.width() * x).toInt(), (r.top + r.height() * y).toInt())
            fun frame() = count(r, 0xFFFF3B30.toInt())
            scene("Lepas", color(0xFF1D4ED8.toInt()).copy(w = 0.4f, h = 0.4f, x = 0.25f, y = 0.3f), LayerDefaults.create(LayerType.Text, "Judul").copy(text = "JUDUL", x = 0.7f, y = 0.7f, textSize = 0.12f)); Thread.sleep(1500)
            say("LEPAS awal bingkai=${frame()}"); at(0.25f, 0.3f); Thread.sleep(900); say("LEPAS dipilih bingkai=${frame()}"); shot("lepas-dipilih"); at(0.9f, 0.15f); Thread.sleep(900); say("LEPAS ruang kosong di panggung bingkai=${frame()}"); shot("lepas-panggung")
            at(0.25f, 0.3f); Thread.sleep(900); tap(str(R.string.dock_tab_overlay)); say("LEPAS dipilih lagi bingkai=${frame()}"); ui.click(ui.displayWidth * 85 / 100, ui.displayHeight * 72 / 100); Thread.sleep(900); say("LEPAS ruang kosong di daftar bingkai=${frame()}"); shot("lepas-daftar")
            at(0.25f, 0.3f); Thread.sleep(900); ui.click(r.centerX(), (r.top - 20).coerceAtLeast(90)); Thread.sleep(900); say("LEPAS di luar gambar bingkai=${frame()}")
        }

        step("ganti") {
            // Warna ke kamera berulang-ulang: kamera tidak boleh hitam.
            arah(false); studio(); val pink = 0xFFFF00FF.toInt(); val a = scene("Ganti warna", color(pink)); Thread.sleep(1500); val r = area(pink)
            val b = scene("Ganti kamera", LayerDefaults.video(SourceKind.Camera, null, "Kamera")); var black = 0; val note = StringBuilder()
            fun lit(): Int { val x = screen(); var k = 0; var n = 0; for (i in r.top + 20 until r.bottom - 20 step 9) for (j in r.left + 20 until r.right - 20 step 9) { n++; val c = x.getPixel(j, i); if (Color.red(c) + Color.green(c) + Color.blue(c) > 90 && !near(c, pink, 60)) k++ }; return k * 100 / n }
            Thread.sleep(3000); say("GANTI awal terang=${lit()}%")
            repeat(14) { i -> main { cek.overlay().setActiveScene(a) }; Thread.sleep(400L + 170 * (i % 4)); main { cek.overlay().setActiveScene(b) }; val t = SystemClock.elapsedRealtime(); val ok = until(7000) { lit() > 40 }; note.append("${if (ok) "${SystemClock.elapsedRealtime() - t}ms" else "HITAM"} "); if (!ok) { black++; if (black == 1) shot("ganti-hitam") } }
            say("GANTI hitam=$black dari 14: $note"); shot("ganti")
        }

        step("kunci") {
            // API key YouTube yang salah harus langsung ketahuan.
            arah(true); studio(); ui.pressBack(); Thread.sleep(1500); tap(str(R.string.tab_settings)); Thread.sleep(1500)
            seek(str(R.string.youtube_key_create)); ui.swipe(ui.displayWidth / 2, ui.displayHeight * 60 / 100, ui.displayWidth / 2, ui.displayHeight * 45 / 100, 60); Thread.sleep(800)
            ui.findObjects(By.clazz("android.widget.EditText")).lastOrNull()?.setText("AIzaSyA-uji-uji-uji-uji-uji-uji-uji-uji"); Thread.sleep(6000); shot("kunci-salah")
            ui.findObjects(By.clazz("android.widget.EditText")).lastOrNull()?.setText(""); Thread.sleep(800); tap(str(R.string.tab_studio)); Thread.sleep(3000)
        }

        step("modestudio") {
            // Studio Mode: meter di sela Preview dan Program, di layar mendatar dan tegak.
            arah(false); studio(); val a = scene("Program", color(0xFF1D4ED8.toInt()), LayerDefaults.create(LayerType.Text, "Judul").copy(text = "PROGRAM")); scene("Preview", LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji")); main { cek.overlay().setActiveScene(a) }; Thread.sleep(1500)
            tap(str(R.string.dock_tab_controls)); Thread.sleep(800); shot("studio-kontrol")
            repeat(3) { fresh(); if (ui.findObject(By.text(any(str(R.string.studio_mode)))) == null) { ui.swipe(ui.displayWidth * 85 / 100, ui.displayHeight * 65 / 100, ui.displayWidth * 85 / 100, ui.displayHeight * 45 / 100, 50); Thread.sleep(700) } }
            tap(str(R.string.studio_mode)); Thread.sleep(3500); shot("studio-mendatar"); tap(str(R.string.dock_minimize)); Thread.sleep(3500); shot("studio-lebar")
            arah(true); studio(); Thread.sleep(3500); shot("studio-tegak")
            arah(false); studio(); tap(str(R.string.dock_tab_controls)); Thread.sleep(800); tap(str(R.string.studio_mode)); Thread.sleep(1500)
        }

        step("ubah") {
            // Setelan diganti berkali-kali saat gambar sedang jalan: aplikasi tidak boleh berhenti dan gambarnya harus kembali.
            arah(false); studio(); val pink = 0xFFFF00FF.toInt(); scene("Ubah", color(pink), LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji").copy(w = 0.3f, h = 0.3f, x = 0.2f, y = 0.2f)); Thread.sleep(2500)
            fun put(f: (com.yuklive.app.core.settings.StreamSettings) -> com.yuklive.app.core.settings.StreamSettings) = runBlocking { cek.settings().update(f) }
            repeat(40) { i -> put { it.copy(resolution = if (i % 2 == 0) com.yuklive.app.core.settings.Resolution.HD720 else com.yuklive.app.core.settings.Resolution.FHD1080, fps = if (i % 3 == 0) 24 else 30) }; Thread.sleep(350L + 230 * (i % 5)) }
            say("UBAH mutu: gambar ${if (until(30000) { area(pink).width() > 300 }) "ADA" else "HILANG"}")
            run {
                // Bitrate diubah beruntun: gambarnya tidak boleh berkedip, dan live memakai angka terakhir.
                fun used() = main { val e = cek.engine(); (e.javaClass.getDeclaredField("preparedWith").apply { isAccessible = true }.get(e) as com.yuklive.app.core.settings.StreamSettings?)?.videoBitrateKbps }
                Thread.sleep(2500); val before = used()
                repeat(20) { i -> put { it.copy(videoBitrateKbps = 3000 + 100 * i) }; Thread.sleep(120) }
                val during = used(); Thread.sleep(2500); say("UBAH bitrate: sebelum=$before selama diubah=$during sesudah=${used()} gambar ${if (until(15000) { area(pink).width() > 300 }) "ADA" else "HILANG"}")
                put { it.copy(videoBitrateKbps = 5500) }; until(3000) { cek.engine().state.value.settings.videoBitrateKbps == 5500 }
                main { cek.engine().goLive(com.yuklive.app.core.destination.Destination(platform = com.yuklive.app.core.destination.Platform.CustomRtmp, name = "Uji", server = "rtmp://10.0.2.2:1935/live2", streamKey = "ubah")) }
                say("UBAH live tepat setelah bitrate diganti: dipakai=${used()} tersambung=${until(30_000) { cek.engine().state.value.phase is com.yuklive.app.stream.StreamPhase.Live }}"); Thread.sleep(2500); main { cek.engine().endLive() }; Thread.sleep(2500); ui.pressBack(); Thread.sleep(800); studio()
                say("UBAH setelah live: gambar ${if (until(15000) { area(pink).width() > 300 }) "ADA" else "HILANG"}")
            }
            repeat(8) { i -> put { it.copy(dualOutput = i % 2 == 0) }; Thread.sleep(500L + 300 * (i % 3)) }
            say("UBAH dua output: gambar ${if (until(9000) { area(pink).width() > 300 }) "ADA" else "HILANG"}")
            repeat(6) { i -> put { it.copy(orientation = if (i % 2 == 0) com.yuklive.app.core.settings.StreamOrientation.Portrait else com.yuklive.app.core.settings.StreamOrientation.Landscape) }; Thread.sleep(900L + 500 * (i % 3)) }
            say("UBAH arah: gambar ${if (until(9000) { area(pink).width() > 300 }) "ADA" else "HILANG"}")
            repeat(8) { i -> say("UBAH putaran $i"); put { it.copy(cleanRecord = i % 3 != 2, dualOutput = i % 2 == 0) }; Thread.sleep(800); main { cek.engine().toggleRecording() }; Thread.sleep(2500L + 200 * i); main { cek.engine().toggleRecording() }; Thread.sleep(700); put { it.copy(cleanRecord = false, dualOutput = false) }; Thread.sleep(500) }
            say("UBAH rekam bersih: gambar ${if (until(9000) { area(pink).width() > 300 }) "ADA" else "HILANG"} galat=${com.yuklive.app.core.diagnostics.CrashReporter.reports(ctx).size}"); shot("ubah")
            put { com.yuklive.app.core.settings.StreamSettings(orientation = it.orientation) }
        }

        step("remote") {
            main { cek.remote().start() }
            Thread.sleep(500)
            say("REMOTE pin=${cek.remote().state.value.pin} url=${cek.remote().state.value.url}")
            Thread.sleep((args.getString("tunggu")?.toLongOrNull() ?: 50L) * 1000)
            say("setelah remote: program=${cek.engine().programScene.value.name} rekam=${cek.engine().state.value.recording}")
            main { cek.remote().stop() }
        }

        step("pengaturan") {
            ui.pressBack(); Thread.sleep(1500)
            if (find(str(R.string.tab_settings), 2000) == null) { ui.pressBack(); Thread.sleep(1000) }
            tap(str(R.string.tab_settings)); Thread.sleep(1500); shot("pengaturan")
            repeat(7) { ui.swipe(ui.displayWidth / 2, ui.displayHeight * 3 / 4, ui.displayWidth / 2, ui.displayHeight / 5, 40); Thread.sleep(900); shot("pengaturan-${it + 2}") }
        }
        step("tukar") {
            // Panel ditarik, dibuka, ditutup, layar diperbesar, Studio ditinggal sebentar: video harus terus berjalan.
            fun play(name: String): OverlayLayer { val v = LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), name); scene(name, v); Thread.sleep(3500); return v }
            fun check(v: OverlayLayer, what: String, act: () -> Unit) {
                val a = main { cek.engine().mediaStatus(v.id) }; val t0 = SystemClock.elapsedRealtime()
                if (a == null) { say("TUKAR $what: video mati sebelum mulai"); return }
                var low = a.positionMs; var jump = ""; var gone = 0
                val stop = java.util.concurrent.atomic.AtomicBoolean(); val watch = Thread { try { while (!stop.get()) { Thread.sleep(120); val s = main { cek.engine().mediaStatus(v.id) }; if (s == null) gone++ else { if (s.positionMs < low - 400 && low < a.durationMs - 900) jump += " ${low}->${s.positionMs}"; low = s.positionMs } } } catch (_: InterruptedException) {} }
                watch.start(); act(); Thread.sleep(1200); stop.set(true); watch.join(5000)
                val b = main { cek.engine().mediaStatus(v.id) }; val dt = SystemClock.elapsedRealtime() - t0
                val want = (a.positionMs + dt) % a.durationMs
                say("TUKAR $what: ${if (jump.isEmpty() && gone == 0 && b != null) "LANJUT" else "TERULANG"} mulai=${a.positionMs} lewat=$dt seharusnya=$want sekarang=${b?.positionMs} dur=${a.durationMs} lompat=[$jump] mati=$gone")
            }
            for (p in listOf(false, true)) {
                arah(p); studio(); val v = play(if (p) "Tegak" else "Mendatar"); val w = ui.displayWidth; val h = ui.displayHeight; val n = if (p) "tegak" else "mendatar"
                shot("tukar-$n-awal")
                check(v, "$n tutup panel") { tap(str(R.string.dock_minimize)) }; shot("tukar-$n-tutup")
                check(v, "$n buka tab Audio") { tap(str(R.string.dock_tab_audio)) }
                check(v, "$n tarik panel") { val g = ui.findObject(By.desc(any(str(R.string.dock_drag))))!!.visibleBounds; if (p) { ui.swipe(g.centerX(), g.centerY(), w / 2, h / 10, 40); Thread.sleep(7000) } else ui.swipe(g.centerX(), g.centerY(), w * 45 / 100, g.centerY(), 40) }; shot("tukar-$n-lebar")
                check(v, "$n tarik sampai tertutup") { val g = ui.findObject(By.desc(any(str(R.string.dock_drag))))!!.visibleBounds; if (p) ui.swipe(g.centerX(), g.centerY(), w / 2, h - 60, 40) else ui.swipe(g.centerX(), g.centerY(), w - 60, g.centerY(), 40) }; shot("tukar-$n-tertutup")
                check(v, "$n ketuk pegangan") { val g = ui.findObject(By.desc(any(str(R.string.dock_drag))))!!.visibleBounds; ui.click(g.centerX(), g.centerY()); Thread.sleep(700) }
                check(v, "$n perbesar") { tap(str(R.string.stage_big)) }; shot("tukar-$n-besar")
                check(v, "$n kecilkan") { tap(str(R.string.stage_normal)) }
                check(v, "$n multiview bolak-balik") { tap(str(R.string.multiview_title)); Thread.sleep(800); tap(str(R.string.multiview_title)) }
                check(v, "$n tab Scene") { tap(str(R.string.dock_tab_scenes)); tap(str(R.string.dock_tab_overlay)) }
                check(v, "$n keluar sebentar") { ui.pressBack(); Thread.sleep(300); tap(str(R.string.tab_studio)); Thread.sleep(1500) }; shot("tukar-$n-kembali")
            }
            // Ditinggal lebih lama: input istirahat, lalu menyala lagi.
            val v = play("Lama"); ui.pressBack(); Thread.sleep(5000); say("TUKAR ditinggal lama: status=${main { cek.engine().mediaStatus(v.id) }} preview=${cek.engine().state.value.previewing}")
            tap(str(R.string.tab_studio)); Thread.sleep(3500); say("TUKAR dibuka lagi: status=${main { cek.engine().mediaStatus(v.id) }}"); shot("tukar-lama")
        }

        step("lega") {
            // Tata letak landscape dengan dua scene, media, dan saat merekam.
            arah(false); studio()
            val v = LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji")
            scene("Pembuka", v); scene("Lagu", v.copy(id = "x1"), LayerDefaults.create(LayerType.Music, "Musik"))
            Thread.sleep(2500); shot("lega-panel")
            tap(str(R.string.dock_minimize)); shot("lega-rel")
            main { cek.engine().toggleRecording() }; Thread.sleep(2500); shot("lega-rekam"); main { cek.engine().toggleRecording() }
            tap(str(R.string.status_details)); Thread.sleep(600)
            val at = ui.findObject(By.text(any(str(R.string.status_offline)))); at?.let { ui.click(it.visibleBounds.centerX(), it.visibleBounds.centerY()) }; Thread.sleep(700); shot("lega-info"); ui.pressBack()
            tap(str(R.string.stage_big)); shot("lega-besar"); tap(str(R.string.stage_normal))
            scene("Kamera", LayerDefaults.video(SourceKind.Camera, null, "Kamera")); Thread.sleep(3000); tap(str(R.string.dock_minimize)); shot("lega-kamera")
            tap(str(R.string.bar_camera)); Thread.sleep(1000); shot("lega-atur-kamera"); tap(str(R.string.bar_camera))
            arah(true); shot("lega-potret")
        }

        step("siaran") {
            arah(false); studio()
            val real = listOf("rtmps://a.rtmps.youtube" + ".com:443/live2", "rtmp://a.rtmp.youtube" + ".com/live2", "rtmp://a.rtmps.youtube" + ".com:443/live2", "rtmps://tidakada.youtube.com:443/live2")
            runBlocking { cek.tes().run(real) }.forEach { say("JALUR $it") }
            scene("Siaran", LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji"), LayerDefaults.create(LayerType.Text, "Judul").copy(text = "SIARAN UJI"))
            Thread.sleep(2000)
            // Alamat pertama sengaja mati; jalur kedua (diarahkan ke server uji) harus dipakai sendiri.
            val d = com.yuklive.app.core.destination.Destination(platform = com.yuklive.app.core.destination.Platform.YouTube, name = "YouTube", server = "rtmps://mati.rtmps.youtube.com:443/live2", streamKey = " Abcd-1234-efgh-5678-ijkl ")
            val t0 = SystemClock.elapsedRealtime(); main { cek.engine().goLive(d) }
            Thread.sleep(3500); shot("siaran-gagal-pertama"); say("SIARAN masalah=${cek.engine().state.value.problem}")
            val live = until(60_000) { cek.engine().state.value.phase is com.yuklive.app.stream.StreamPhase.Live }
            say("SIARAN tersambung=$live setelah ${SystemClock.elapsedRealtime() - t0} ms ${cek.engine().stats.value}")
            Thread.sleep(8000); shot("siaran-live"); say("SIARAN ${cek.engine().stats.value.copy(history = emptyList())}")
            tap(str(R.string.dock_minimize)); shot("siaran-live-rel")
            // Panggung ditukar selama live
            ui.pressBack(); Thread.sleep(3000); say("SIARAN di luar Studio ${cek.engine().state.value.phase}"); tap(str(R.string.tab_studio)); Thread.sleep(2500); shot("siaran-kembali")
            // Mode encoder sederhana dipaksa
            main { val e = cek.engine(); val s = e.javaClass.getDeclaredField("stream").apply { isAccessible = true }.get(e); e.javaClass.getDeclaredMethod("saferEncoder", com.yuklive.app.stream.LiveStream::class.java).apply { isAccessible = true }.invoke(e, s) }
            say("SIARAN mode dasar tersambung=${until(60_000) { cek.engine().state.value.phase is com.yuklive.app.stream.StreamPhase.Live }}"); Thread.sleep(6000); shot("siaran-dasar"); say("SIARAN dasar ${cek.engine().stats.value.copy(history = emptyList())}")
            main { cek.engine().endLive(); cek.engine().goLive(d.copy(server = "rtmp://10.0.2.2:1935/live2", platform = com.yuklive.app.core.destination.Platform.CustomRtmp, streamKey = "ulang")) }
            say("SIARAN akhiri lalu langsung live tersambung=${until(20_000) { cek.engine().state.value.phase is com.yuklive.app.stream.StreamPhase.Live }}"); Thread.sleep(6000); shot("siaran-ulang")
            main { cek.engine().endLive() }; Thread.sleep(2500); shot("siaran-selesai"); ui.pressBack(); Thread.sleep(700); studio()
        }

        step("youtube") {
            val api = cek.youtube(); val server = okhttp3.mockwebserver.MockWebServer(); val seen = StringBuilder(); var streams = """{"items":[]}"""; var refuse = false
            val one = """{"id":"S1","snippet":{"title":"OPhoneLive"},"cdn":{"ingestionType":"rtmp","resolution":"variable","ingestionInfo":{"streamName":"abcd-1234-efgh-5678-ijkl","ingestionAddress":"rtmp://a.rtmp.youtube.com/live2","rtmpsIngestionAddress":"rtmps://a.rtmps.youtube.com/live2"}},"contentDetails":{"isReusable":true}}"""
            server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(r: okhttp3.mockwebserver.RecordedRequest): okhttp3.mockwebserver.MockResponse {
                    seen.append("${r.method} ${r.path} auth=${r.getHeader("Authorization")} ${r.body.readUtf8().take(400)}\n"); val p = r.path!!
                    if (refuse) return okhttp3.mockwebserver.MockResponse().setResponseCode(403).setBody("""{"error":{"code":403,"message":"The user is not enabled for live streaming.","errors":[{"reason":"liveStreamingNotEnabled"}]}}""")
                    return okhttp3.mockwebserver.MockResponse().setBody(when { p.startsWith("/channels") -> """{"items":[{"id":"C","snippet":{"title":"Kanal Uji"}}]}"""; p.startsWith("/liveStreams") && r.method == "GET" -> streams; p.startsWith("/liveStreams") -> one; else -> """{"id":"B1"}""" })
                }
            }
            server.start(); val old = api.base; api.base = server.url("").toString().trimEnd('/')
            runBlocking {
                val s = api.stream("tkn"); say("YT baru: ${s.channel} ${s.streamId} ${s.server} ${s.key}")
                streams = """{"items":[${one.replace("S1", "S2").replace("variable", "1080p")},${one.replace("S1", "S3")},${one.replace("S1", "S4").replace("true", "false")}]}"""
                say("YT dipilih: ${api.stream("tkn").streamId}")
                say("YT siaran: ${api.broadcast("tkn", "S3", "<Uji> siaran", com.yuklive.app.core.youtube.YouTubePrivacy.Unlisted, false)}")
                refuse = true; say("YT ditolak: ${runCatching { api.stream("tkn") }.exceptionOrNull().let { (it as? com.yuklive.app.core.youtube.YouTubeError)?.reason ?: it.toString() }}")
            }
            seen.lines().forEach { say("YT $it") }; api.base = old
            // Dialog tujuan
            arah(true); studio(); ui.pressBack(); Thread.sleep(1500)
            tap(str(R.string.home_destinations_add)); Thread.sleep(1500)
            if (find(str(R.string.youtube_login), 1500) == null) tap(str(R.string.home_destinations_add)); Thread.sleep(1200); shot("yt-dialog")
            tap(str(R.string.route_test)); Thread.sleep(10_000)
            ui.swipe(ui.displayWidth / 2, ui.displayHeight * 65 / 100, ui.displayWidth / 2, ui.displayHeight * 35 / 100, 40); Thread.sleep(700); shot("yt-tes")
            ui.swipe(ui.displayWidth / 2, ui.displayHeight * 35 / 100, ui.displayWidth / 2, ui.displayHeight * 70 / 100, 40); Thread.sleep(700)
            tap(str(R.string.youtube_login)); Thread.sleep(6000); shot("yt-masuk"); ui.pressBack(); Thread.sleep(2000); shot("yt-batal")
            repeat(3) { if (ui.findObject(By.text(any(str(R.string.tab_studio)))) == null) { ui.pressBack(); Thread.sleep(1200) } }
        }

        step("tetap") {
            // Selama live, gambar di panggung harus kembali setelah ukurannya berubah atau Studio dibuka lagi.
            val pink = 0xFFFF00FF.toInt(); arah(false); studio(); scene("Tetap", color(pink)); Thread.sleep(2000)
            fun back(name: String, ms: Long = 25_000) { val t = SystemClock.elapsedRealtime(); val ok = until(ms) { val b = screen(); var k = 0; for (y in 0 until b.height step 12) for (x in 0 until b.width step 12) if (near(b.getPixel(x, y), pink)) k++; k > 1500 }; say("TETAP $name: ${if (ok) "ADA" else "HITAM"} setelah ${SystemClock.elapsedRealtime() - t} ms") }
            back("sebelum live")
            main { cek.engine().goLive(com.yuklive.app.core.destination.Destination(platform = com.yuklive.app.core.destination.Platform.CustomRtmp, name = "Uji", server = "rtmp://10.0.2.2:1935/live2", streamKey = "tetap")) }
            say("TETAP live=${until(30_000) { cek.engine().state.value.phase is com.yuklive.app.stream.StreamPhase.Live }}"); Thread.sleep(2000); back("live")
            repeat(3) { i -> tap(str(R.string.dock_minimize)); back("tutup $i"); tap(str(R.string.dock_tab_scenes)); back("buka $i") }
            tap(str(R.string.stage_big)); back("perbesar"); shot("tetap-besar"); tap(str(R.string.stage_normal)); back("kecilkan")
            ui.pressBack(); Thread.sleep(4000); tap(str(R.string.tab_studio)); back("keluar 4 dtk"); shot("tetap-kembali")
            ui.pressHome(); Thread.sleep(4000); ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); back("latar belakang"); shot("tetap-latar")
            main { cek.engine().endLive() }; Thread.sleep(2500); ui.pressBack(); Thread.sleep(1000); studio(); back("selesai")
        }

        step("panas") {
            // Beban CPU di keadaan yang sering dipakai; dibandingkan sebelum dan sesudah diubah.
            arah(false); studio()
            val video = LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji")
            scene("Panas warna", color(0xFF1D4ED8.toInt())); Thread.sleep(3000); cpu("warna")
            scene("Panas foto", LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("hijau.jpg")).toString(), "Foto")); Thread.sleep(3000); cpu("foto")
            scene("Panas video", video); Thread.sleep(3000); cpu("video")
            scene("Panas kamera", LayerDefaults.video(SourceKind.Camera, null, "Kamera"), LayerDefaults.create(LayerType.Text, "Judul").copy(text = "KAMERA")); Thread.sleep(4000); cpu("kamera")
            main { cek.engine().goLive(com.yuklive.app.core.destination.Destination(platform = com.yuklive.app.core.destination.Platform.CustomRtmp, name = "Uji", server = "rtmp://10.0.2.2:1935/live2", streamKey = "panas")) }
            say("PANAS live=${until(30_000) { cek.engine().state.value.phase is com.yuklive.app.stream.StreamPhase.Live }}"); Thread.sleep(4000); cpu("live kamera")
            scene("Panas live video", video.copy(id = "pv")); Thread.sleep(3000); cpu("live video")
            scene("Panas live warna", color(0xFF1D4ED8.toInt())); Thread.sleep(3000); cpu("live warna")
            val s0 = cek.engine().stats.value; ui.pressHome(); Thread.sleep(4000); cpu("live latar belakang warna"); say("PANAS latar ${cek.engine().state.value.phase} ${cek.engine().stats.value.copy(history = emptyList())} sebelumnya ${s0.copy(history = emptyList())}")
            main { cek.overlay().setActiveScene(cek.overlay().document.value.scenes.first { it.name == "Panas live video" }.id) }; Thread.sleep(3000); cpu("live latar belakang video")
            ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(3000); main { cek.engine().endLive() }; Thread.sleep(2500); ui.pressBack(); Thread.sleep(900); studio()
        }

        step("aman") {
            // Garis area aman di atas gambar terang dan gelap.
            arah(false); studio()
            runBlocking { cek.settings().update { it.copy(safeArea = true) } }
            listOf("terang" to 0xFFFFFFFF.toInt(), "gelap" to 0xFF101010.toInt(), "abu" to 0xFF808080.toInt()).forEach { (n, c) -> scene("Aman $n", color(c)); Thread.sleep(1500); shot("aman-$n") }
            main { cek.engine() }; tap(str(R.string.multiview_title)); Thread.sleep(2500); shot("aman-multiview"); tap(str(R.string.multiview_title)); Thread.sleep(1500)
            main { cek.engine().setStudioMode(true) }; Thread.sleep(3500); shot("aman-studio-mode"); tap(str(R.string.dock_minimize)); Thread.sleep(2500); shot("aman-studio-mode-lebar"); tap(str(R.string.dock_tab_overlay))
            arah(true); studio(); Thread.sleep(2500); shot("aman-studio-mode-tegak"); main { cek.engine().setStudioMode(false) }; Thread.sleep(1500); arah(false); studio()
            runBlocking { cek.settings().update { it.copy(safeArea = false) } }
        }

        step("kendali") {
            // Pindah ke scene media berkali-kali: tombol putar/jeda harus selalu ada.
            arah(false); studio()
            val a = scene("Biasa", color(0xFF1D4ED8.toInt()))
            val clean = File(ctx.filesDir, "cek/video-uji"); file("video.mp4").copyTo(clean, true)
            val m = scene("Dengan media", LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji"))
            var hilang = 0; val lama = ArrayList<Long>()
            repeat(10) { i ->
                main { cek.overlay().setActiveScene(a) }; Thread.sleep(700L + 300 * (i % 3)); main { cek.overlay().setActiveScene(m) }
                val t = SystemClock.elapsedRealtime(); val ok = until(4000) { ui.findObject(By.desc(any(str(R.string.media_pause)))) != null || ui.findObject(By.desc(any(str(R.string.media_play)))) != null }
                if (ok) lama.add(SystemClock.elapsedRealtime() - t) else { hilang++; if (hilang == 1) shot("kendali-hilang") }
            }
            say("KENDALI hilang=$hilang dari 10, muncul setelah $lama ms"); shot("kendali")
            // Nama file tanpa ekstensi dan jenis yang tidak dikenal sistem
            scene("Tanpa ekstensi", LayerDefaults.video(SourceKind.Media, Uri.fromFile(clean).toString(), "Tanpa ekstensi")); Thread.sleep(2500)
            say("KENDALI tanpa ekstensi: ada=${ui.findObject(By.desc(any(str(R.string.media_pause)))) != null} status=${main { cek.engine().mediaStatus(cek.overlay().document.value.activeScene.layers.first().id) }}"); shot("kendali-tanpa-ekstensi")
            tap(str(R.string.stage_big)); Thread.sleep(700); shot("kendali-besar"); tap(str(R.string.stage_normal))
        }

        step("goyang") {
            // Pipeline dihentikan dan dinyalakan lagi berkali-kali dengan cepat; gambarnya harus kembali sendiri.
            val pink = 0xFFFF00FF.toInt()
            tap(str(R.string.tab_studio)); Thread.sleep(4000); studio()
            scene("Goyang", color(pink))
            fun share(): Int { val b = screen(); var k = 0; for (y in 0 until b.height step 12) for (x in 0 until b.width step 12) if (near(b.getPixel(x, y), pink)) k++; return k }
            /** Tunggu sampai gambarnya muncul dan bertahan; dicatat berapa lama. */
            fun stage(name: String): Boolean {
                val t = SystemClock.elapsedRealtime(); var kept = 0; var seenAt = 0L; val log = StringBuilder()
                while (SystemClock.elapsedRealtime() - t < 25_000) {
                    val k = share(); val now = SystemClock.elapsedRealtime() - t
                    log.append("${now / 100}:$k ")
                    if (k > 400) { if (kept++ == 0) seenAt = now; if (now - seenAt > 5000) { say("$name: ADA setelah $seenAt ms [$log]"); return true } } else kept = 0
                    Thread.sleep(250)
                }
                say("$name: HITAM [$log] perf=${cek.engine().perf.value} ${cek.engine().state.value}"); shot("hitam-" + name.replace(' ', '-').replace(':', '-')); return false
            }
            stage("awal")
            repeat(3) { putaran ->
                repeat(8) { i ->
                    runBlocking { cek.settings().update { it.copy(orientation = if (i % 2 == 0) com.yuklive.app.core.settings.StreamOrientation.Landscape else com.yuklive.app.core.settings.StreamOrientation.Portrait, fps = if (i % 3 == 0) 24 else 30) } }
                    Thread.sleep(100L + 250L * ((i + putaran) % 4))
                }
                portrait = true; Thread.sleep(3000); stage("orientasi bolak-balik $putaran")
            }
            repeat(5) { main { cek.engine().toggleRecording() }; Thread.sleep(700); main { cek.engine().toggleRecording() }; Thread.sleep(300) }
            Thread.sleep(1500); stage("rekam-berhenti")
            repeat(3) { putaran ->
                repeat(4) { ui.pressBack(); Thread.sleep(400L + 200 * putaran); tap(str(R.string.tab_studio)); Thread.sleep(300L + 200 * putaran) }
                Thread.sleep(1500); studio(); stage("keluar-masuk Studio $putaran")
            }
            repeat(4) { ui.pressHome(); Thread.sleep(600); ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(900) }
            Thread.sleep(1500); stage("latar belakang")
            arah(false); runBlocking { cek.settings().update { it.copy(dualOutput = true) } }; Thread.sleep(3500)
            repeat(6) { i -> runBlocking { cek.settings().update { it.copy(dualOutput = i % 2 != 0) } }; Thread.sleep(500) }
            Thread.sleep(3000); stage("dua panggung bolak-balik"); shot("goyang-dua")
            ui.pressHome(); Thread.sleep(1500); ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(3000)
            stage("9-16 latar belakang"); shot("goyang-dua-latar")
            runBlocking { cek.settings().update { it.copy(dualOutput = false) } }; arah(true); Thread.sleep(3000); stage("akhir"); shot("goyang-akhir")
        }

        step("multi") {
            // Multiview dengan berbagai jumlah scene: kotaknya tidak boleh terpotong.
            fun bar(i: Int) = LayerDefaults.video(SourceKind.ColorBar, null, "Bar $i")
            val warna = listOf(0xFFE53935, 0xFF1E88E5, 0xFF43A047, 0xFFFDD835, 0xFF8E24AA, 0xFFFB8C00, 0xFF00ACC1, 0xFF6D4C41).map { it.toInt() }
            fun isi(n: Int) { val s = (0 until n).map { i -> Scene(name = "Scene ${i + 1}", layers = listOf(if (i == 1) bar(i) else color(warna[i]), LayerDefaults.create(LayerType.Text, "T").copy(text = "KIRI", x = 0.12f, y = 0.1f), LayerDefaults.create(LayerType.Text, "T").copy(text = "KANAN", x = 0.88f, y = 0.9f))) }; main { cek.overlay().update { d -> d.copy(scenes = s, activeSceneId = s[0].id) } } }
            arah(false); studio()
            for (n in listOf(1, 3, 8)) { isi(n); Thread.sleep(1200); tap(str(R.string.multiview_title)); Thread.sleep(2500); shot("multi-datar-$n"); tap(str(R.string.multiview_title)); Thread.sleep(1500) }
            isi(4); Thread.sleep(800); tap(str(R.string.multiview_title)); Thread.sleep(2500)
            val ids = cek.overlay().document.value.scenes.map { it.id }
            main { cek.engine().transitionToScene(ids[1]) }; Thread.sleep(2000); shot("multi-pindah-bar"); main { cek.engine().transitionToScene(ids[2]) }; Thread.sleep(2000); shot("multi-pindah-warna")
            tap(str(R.string.dock_tab_controls)); Thread.sleep(2500); shot("multi-panel-dibuka"); tap(str(R.string.dock_minimize)); Thread.sleep(2500); shot("multi-panel-ditutup")
            tap(str(R.string.multiview_title)); Thread.sleep(1500)
            main { cek.engine().setStudioMode(true) }; Thread.sleep(500)
            arah(true); studio(); for (n in listOf(2, 6)) { isi(n); Thread.sleep(1200); tap(str(R.string.multiview_title)); Thread.sleep(2500); shot("multi-tegak-$n"); tap(str(R.string.multiview_title)); Thread.sleep(1500) }
            main { cek.engine().setStudioMode(false) }
        }

        step("transisi") {
            // Direkam, lalu gambarnya diperiksa satu per satu: tidak boleh ada yang hitam di antara dua scene.
            arah(false); studio(); Thread.sleep(1500)
            fun teks(s: String) = LayerDefaults.create(LayerType.Text, s).copy(text = s, x = 0.5f, y = 0.5f, textSize = 0.12f)
            val s = listOf(
                Scene(name = "Merah", layers = listOf(color(0xFFE53935.toInt()), teks("MERAH"))), Scene(name = "Biru", layers = listOf(color(0xFF1E88E5.toInt()), teks("BIRU"))),
                Scene(name = "Kamera", layers = listOf(LayerDefaults.video(SourceKind.Camera, null, "Kamera HP").fittedTo(frame), teks("KAMERA"))),
                Scene(name = "Video", layers = listOf(LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji"), teks("VIDEO"))),
            )
            main { cek.overlay().update { d -> d.copy(scenes = s, activeSceneId = s[0].id) } }; Thread.sleep(1500)
            for (gaya in listOf("Cut", "Fade", "Slide", "Wipe", "Move")) {
                val g = com.yuklive.app.core.settings.TransitionType.entries.firstOrNull { it.name == gaya } ?: continue
                runBlocking { cek.settings().update { it.copy(transition = g) } }; main { cek.overlay().setActiveScene(s[0].id) }; Thread.sleep(2500)
                main { cek.engine().toggleRecording() }; Thread.sleep(3000); val t0 = SystemClock.elapsedRealtime()
                for (i in listOf(1, 0, 2, 0, 3, 1)) { say("TRANSISI $gaya ke ${s[i].name} ${SystemClock.elapsedRealtime() - t0} ms"); main { cek.engine().transitionToScene(s[i].id) }; if (i == 1) { Thread.sleep(120); shot("transisi-$gaya-$i") }; Thread.sleep(2600) }
                main { cek.engine().toggleRecording() }; Thread.sleep(3500)
            }
            say("TRANSISI galat=${com.yuklive.app.core.diagnostics.CrashReporter.reports(ctx).size}")
            runBlocking { cek.settings().update { it.copy(transition = com.yuklive.app.core.settings.TransitionType.Fade) } }; arah(true)
        }

        step("pustaka") {
            // Pustaka C yang baru: penerima RTMP bangunan sendiri dan Vosk versi baru.
            org.vosk.LibVosk.setLogLevel(org.vosk.LogLevel.WARNINGS); say("PUSTAKA vosk termuat")
            arah(false); studio()
            val id = main { cek.network().create() }
            main { cek.network().save(id, com.yuklive.app.video.network.NetworkInputConfig(type = com.yuklive.app.video.network.NetworkInputType.Rtmp, url = "rtmp://10.0.2.2:1935/masuk/uji")) }
            scene("RTMP", LayerDefaults.video(SourceKind.Wifi, id, "RTMP"))
            val t = SystemClock.elapsedRealtime(); val ok = until(40_000) { cek.network().isPlaying(id) }
            say("PUSTAKA rtmp=$ok ${SystemClock.elapsedRealtime() - t} ms ${cek.network().states.value[id]}"); Thread.sleep(2500); shot("pustaka-rtmp")
            main { cek.network().remove(id) }
        }

        step("tirai") {
            // Video transisi (stinger) dan putar ulang: direkam, tidak boleh ada gambar hitam.
            val lama = pro(true); arah(false); studio(); Thread.sleep(1000)
            fun teks(s: String) = LayerDefaults.create(LayerType.Text, s).copy(text = s, x = 0.5f, y = 0.5f, textSize = 0.12f)
            val s = listOf(Scene(name = "Merah", layers = listOf(color(0xFFE53935.toInt()), teks("MERAH"))), Scene(name = "Video", layers = listOf(LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji"), teks("VIDEO"))))
            main { cek.overlay().update { d -> d.copy(scenes = s, activeSceneId = s[0].id) } }
            runBlocking { cek.settings().update { it.copy(transition = com.yuklive.app.core.settings.TransitionType.Stinger, stingerUri = Uri.fromFile(file("tirai.mp4")).toString(), stingerPointMs = 1000, replaySeconds = 15, replayPlaySeconds = 3, replaySpeed = 50) } }; Thread.sleep(2500)
            main { cek.engine().toggleRecording() }; Thread.sleep(3000); val t0 = SystemClock.elapsedRealtime(); fun at() = SystemClock.elapsedRealtime() - t0
            say("TIRAI ke Video ${at()}"); main { cek.engine().transitionToScene(s[1].id) }; Thread.sleep(700); shot("tirai-1"); Thread.sleep(5000)
            say("TIRAI ke Merah ${at()}"); main { cek.engine().transitionToScene(s[0].id) }; Thread.sleep(6000)
            say("TIRAI program=${cek.overlay().document.value.activeScene.name}")
            say("TIRAI putar ulang ${at()}"); main { cek.engine().playReplay() }; until(6000) { cek.engine().state.value.replaying }; Thread.sleep(3000); shot("putar-ulang"); until(15_000) { !cek.engine().state.value.replaying }; say("TIRAI putar ulang selesai ${at()}"); Thread.sleep(1500)
            main { cek.engine().toggleRecording() }; Thread.sleep(3500)
            say("TIRAI galat=${com.yuklive.app.core.diagnostics.CrashReporter.reports(ctx).size}")
            runBlocking { cek.settings().update { it.copy(transition = com.yuklive.app.core.settings.TransitionType.Fade, stingerUri = "") } }; pro(false, lama); arah(true)
        }

        step("memori") {
            // Dibandingkan antara versi lama dan baru: memori dan CPU di tiga keadaan yang sama.
            arah(false); studio()
            fun teks(s: String) = LayerDefaults.create(LayerType.Text, s).copy(text = s, x = 0.5f, y = 0.2f, textSize = 0.08f)
            val s = listOf(
                Scene(name = "Kamera", layers = listOf(LayerDefaults.video(SourceKind.Camera, null, "Kamera HP").fittedTo(frame), teks("KAMERA"))),
                Scene(name = "Video", layers = listOf(LayerDefaults.video(SourceKind.Media, Uri.fromFile(file("video.mp4")).toString(), "Video uji"), teks("VIDEO"))),
                Scene(name = "Merah", layers = listOf(color(0xFFE53935.toInt()), teks("MERAH"))), Scene(name = "Biru", layers = listOf(color(0xFF1E88E5.toInt()), teks("BIRU"))),
            )
            main { cek.overlay().update { d -> d.copy(scenes = s, activeSceneId = s[0].id) } }
            fun jiffies(dir: String) = runCatching { File("$dir/stat").readText().substringAfterLast(") ").split(' ').let { it[11].toLong() + it[12].toLong() } }.getOrDefault(0L)
            fun threads() = File("/proc/self/task").listFiles().orEmpty().associate { d -> (d.name + " " + runCatching { File(d, "comm").readText().trim() }.getOrDefault("?")) to jiffies(d.path) }
            fun ukur(n: String) {
                Thread.sleep(6000); repeat(2) { System.gc(); System.runFinalization(); Thread.sleep(700) }
                val a = jiffies("/proc/self"); val ta = threads(); Thread.sleep(10_000); val b = jiffies("/proc/self"); val tb = threads()
                val top = tb.map { (k, v) -> k to (v - (ta[k] ?: 0L)) }.groupBy { it.first.substringAfter(' ') }.map { (k, l) -> k to l.sumOf { it.second } }.sortedByDescending { it.second }.take(14).joinToString { "${it.first}=${it.second / 10f}" }
                val m = ui.executeShellCommand("dumpsys meminfo ${ctx.packageName}").lines()
                fun row(x: String) = m.firstOrNull { it.trim().startsWith(x) }?.trim()?.replace(Regex(" +"), " ")
                say("MEMORI $n cpu=${(b - a) / 10f}% ${row("Java Heap:")} | ${row("Native Heap:")} | ${row("Graphics:")} | ${row("TOTAL PSS:")} perf=${cek.engine().perf.value}")
                say("MEMORI $n utas: $top")
                if (n == "studio" || n == "multiview") peta(n)
            }
            ukur("studio"); shot("memori-studio")
            main { cek.engine().toggleRecording() }; ukur("rekam"); main { cek.engine().toggleRecording() }; Thread.sleep(3500)
            ukur("setelah rekam")
            tap(str(R.string.multiview_title)); ukur("multiview"); shot("memori-multiview"); tap(str(R.string.multiview_title)); Thread.sleep(1500)
            arah(true)
        }

        step("google") {
            // Google Play Services memulai ulang dirinya saat aplikasi dipakai: aplikasi ini tidak boleh ikut ditutup.
            arah(false); studio(); scene("Google", LayerDefaults.video(SourceKind.Camera, null, "Kamera HP")); main { cek.engine().toggleRecording() }; Thread.sleep(4000)
            for (i in 1..3) { say("GOOGLE dihentikan $i"); ui.executeShellCommand("am force-stop com.google.android.gms"); Thread.sleep(6000); say("GOOGLE $i aplikasi masih jalan, rekam=${cek.engine().state.value.recording}") }
            main { cek.engine().toggleRecording() }; Thread.sleep(3000); say("GOOGLE galat=${com.yuklive.app.core.diagnostics.CrashReporter.reports(ctx).size}")
        }
        say("SELESAI")
    }
}

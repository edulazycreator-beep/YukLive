package com.wartamimi.opgdesigner

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.wartamimi.opgdesigner.core.*
import com.wartamimi.opgdesigner.ui.PropTab
import java.io.File
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class CekJari {
    private val ins: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var model: AppModel
    private lateinit var f: Rect

    private fun <T> ui(act: () -> T): T { var r: T? = null; ins.runOnMainSync { r = act() }; return r as T }
    private fun find(n: AccessibilityNodeInfo?, d: String): AccessibilityNodeInfo? {
        if (n == null) return null
        if (n.contentDescription?.toString() == d) return n
        for (i in 0 until n.childCount) find(n.getChild(i), d)?.let { return it }
        return null
    }

    @Before fun buka() {
        val a = ins.startActivitySync(Intent(ins.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        model = ui { ViewModelProvider(a)[AppModel::class.java] }
        val t = SystemClock.uptimeMillis(); while (model.designs == null && SystemClock.uptimeMillis() - t < 20_000) Thread.sleep(50)
        ui { model.createEmpty(); if (model.snapping) model.toggleSnap() }
        Thread.sleep(1500)
        val b = Rect()
        for (i in 0..20) { val n = find(ins.uiAutomation.rootInActiveWindow, ins.targetContext.getString(R.string.stage)); if (n != null) { n.getBoundsInScreen(b); break }; Thread.sleep(500) }
        val m = 14 * ins.targetContext.resources.displayMetrics.density
        val fw = minOf(b.width() - m * 2, (b.height() - m * 2) * 16 / 9)
        val fh = fw * 9 / 16
        f = Rect((b.exactCenterX() - fw / 2).toInt(), (b.exactCenterY() - fh / 2).toInt(), (b.exactCenterX() + fw / 2).toInt(), (b.exactCenterY() + fh / 2).toInt())
        println("KANVAS $b FRAME $f")
        assertTrue(f.width() > 300)
    }

    private fun jari(from: List<Pair<Float, Float>>, to: List<Pair<Float, Float>>, steps: Int = 24) {
        val t0 = SystemClock.uptimeMillis()
        fun px(p: Pair<Float, Float>) = MotionEvent.PointerCoords().apply { x = f.left + p.first * f.width(); y = f.top + p.second * f.height(); pressure = 1f; size = 1f }
        val props = Array(from.size) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        fun send(action: Int, n: Int, k: Float) {
            val c = Array(n) { i -> px(from[i].first + (to[i].first - from[i].first) * k to from[i].second + (to[i].second - from[i].second) * k) }
            val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), action, n, props, c, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            ins.uiAutomation.injectInputEvent(e, true); e.recycle()
        }
        send(MotionEvent.ACTION_DOWN, 1, 0f)
        for (i in 1 until from.size) send(MotionEvent.ACTION_POINTER_DOWN or (i shl 8), i + 1, 0f)
        for (s in 1..steps) { send(MotionEvent.ACTION_MOVE, from.size, s / steps.toFloat()); Thread.sleep(12) }
        for (i in from.size - 1 downTo 1) send(MotionEvent.ACTION_POINTER_UP or (i shl 8), i + 1, 1f)
        send(MotionEvent.ACTION_UP, 1, 1f)
        Thread.sleep(350)
    }

    private val kotak = OverlayLayer(type = LayerType.Shape, name = "", x = 0.4f, y = 0.4f, w = 0.4f, h = 0.4f, fillColor = 0xFF519D48.toInt())
    private fun l() = ui { model.layer!! }

    @Test fun geserTarikPutar() {
        ui { model.addLayer(kotak) }
        jari(listOf(0.4f to 0.4f), listOf(0.5f to 0.5f))
        l().let { println("GESER ${it.x} ${it.y}"); assertEquals(0.5f, it.x, 0.02f); assertEquals(0.5f, it.y, 0.02f) }
        // sudut kanan bawah ditarik: kiri atas tetap
        val a = l(); val kiri = a.x - a.w / 2; val atas = a.y - a.h / 2
        jari(listOf(a.x + a.w / 2 to a.y + a.h / 2), listOf(a.x + a.w / 2 + 0.1f to a.y + a.h / 2 + 0.1f))
        l().let { println("TARIK $it"); assertEquals(0.5f, it.w, 0.02f); assertEquals(0.5f, it.h, 0.03f); assertEquals(kiri, it.x - it.w / 2, 0.003f); assertEquals(atas, it.y - it.h / 2, 0.003f) }
        ui { model.undo() }; assertEquals(a.w, l().w, 1e-5f)
        // dua jari: dua kali lebih besar
        ui { model.editLayer { it.copy(x = .5f, y = .5f, w = .2f, h = .2f) } }
        jari(listOf(0.45f to 0.5f, 0.55f to 0.5f), listOf(0.4f to 0.5f, 0.6f to 0.5f))
        l().let { println("CUBIT $it"); assertEquals(0.4f, it.w, 0.05f); assertEquals(0f, it.rotation, 0.1f) }
        // dua jari berputar 90 derajat
        val r = 0.1f
        jari(listOf(0.5f - r to 0.5f, 0.5f + r to 0.5f), listOf(0.5f to 0.5f - r * 16 / 9, 0.5f to 0.5f + r * 16 / 9), 40)
        l().let { println("PUTAR ${it.rotation} ${it.w}"); assertTrue(abs(it.rotation) in 70f..95f) }
        ui { model.undo(); model.undo(); model.undo(); model.undo(); model.undo() }
        assertTrue(ui { model.design!!.layers.isEmpty() && !model.undoState.first })
        ui { repeat(5) { model.redo() } }; assertEquals(1, ui { model.design!!.layers.size })
    }

    @Test fun pilihDanKunci() {
        ui { model.addLayers(listOf(kotak, kotak.copy(id = "b", x = 0.5f, y = 0.5f))); model.pick(null) }
        jari(listOf(0.5f to 0.5f), listOf(0.5f to 0.5f), 1); assertEquals("b", ui { model.selected })
        ui { model.editLayer("b") { it.copy(locked = true) }; model.pick(null) }
        jari(listOf(0.5f to 0.5f), listOf(0.5f to 0.5f), 1); assertEquals(kotak.id, ui { model.selected })
        jari(listOf(0.95f to 0.95f), listOf(0.95f to 0.95f), 1); assertNull(ui { model.selected })
        // kanvas diperbesar dua kali, lalu ketukan di titik yang sama tetap kena
        jari(listOf(0.45f to 0.5f, 0.55f to 0.5f), listOf(0.4f to 0.5f, 0.6f to 0.5f))
        assertNull(ui { model.selected })
        jari(listOf(0.02f to 0.5f), listOf(0.02f to 0.5f), 1); println("SETELAH ZOOM ${ui { model.selected }}"); assertEquals(kotak.id, ui { model.selected })
    }

    private fun gambar(g: OverlayLayer) = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888).also { model.renderer.draw(Canvas(it), 960f, 540f, g, 700L) }

    /** Bentuk ekspor harus sama gambarnya dengan yang ada di kanvas, dan tetap sama setelah ditulis lalu dibaca lagi. */
    @Test fun semuaTemplateSamaSetelahEkspor() {
        val files = OpgFile(ins.targetContext, DesignStore(ins.targetContext), model.fonts)
        var buruk = 0
        for (t in Templates.All) {
            val d = ui { model.designOf(t, true) }.let { d -> d.copy(layers = d.layers.map { it.still() }) }
            val rata = d.copy(tiltX = 0f, tiltY = 0f, motion = LayerMotion.None)
            val asli = ui { gambar(t.build(true).map { it.copy(parts = it.parts.map { p -> p.still() }) }.let { s -> s.singleOrNull { it.type == LayerType.Graphic } ?: Design(name = "", layers = s).flat() }.copy(tiltX = 0f, tiltY = 0f, motion = LayerMotion.None)) }
            val kanvas = ui { gambar(rata.flat()) }
            val ekspor = ui { gambar(model.graphicOf(rata)) }
            val file = File(ins.targetContext.cacheDir, "uji.opg"); files.write(file.outputStream(), ui { model.graphicOf(d) })
            val baca = files.read(Uri.fromFile(file))
            assertEquals(d.layers.size, baca.layers.size); assertEquals(d.tiltX, baca.tiltX, 0f); assertEquals(d.motion, baca.motion)
            val lagi = ui { gambar(baca.copy(tiltX = 0f, tiltY = 0f, motion = LayerMotion.None, layers = baca.layers.map { it.still() }).flat()) }
            fun beda(a: Bitmap, b: Bitmap): Int { var n = 0; for (y in 0 until 540 step 3) for (x in 0 until 960 step 3) { val p = a.getPixel(x, y); val q = b.getPixel(x, y); if (abs(Color.alpha(p) - Color.alpha(q)) + abs(Color.red(p) - Color.red(q)) + abs(Color.green(p) - Color.green(q)) + abs(Color.blue(p) - Color.blue(q)) > 120) n++ }; return n }
            val s = listOf(beda(asli, kanvas), beda(kanvas, ekspor), beda(kanvas, lagi))
            println("TEMPLATE ${t.id} $s"); if (s.any { it > 120 }) buruk++
        }
        assertEquals(0, buruk)
    }

    @Test fun gambarDanHapusLatar() {
        val b = Bitmap.createBitmap(600, 300, Bitmap.Config.ARGB_8888); Canvas(b).apply { drawColor(Color.WHITE); drawCircle(300f, 150f, 100f, android.graphics.Paint().apply { color = Color.RED }) }
        val src = File(ins.targetContext.cacheDir, "foto.png"); src.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        ui { model.addImage(Uri.fromFile(src), "Logo") }
        Thread.sleep(2500)
        ui { model.editLayer { it.copy(scale = 2f, chromaKey = true, keyColor = Color.WHITE, keyOutside = true, keySimilarity = 0.2f) } }
        val png = File(ins.targetContext.cacheDir, "hasil.png"); val opg = File(ins.targetContext.cacheDir, "hasil.opg"); png.delete()
        ui { model.savePng(Uri.fromFile(png), model.design!!); model.saveOpg(Uri.fromFile(opg), model.design!!) }
        Thread.sleep(4000)
        val p = android.graphics.BitmapFactory.decodeFile(png.path)
        println("PNG ${p.width}x${p.height} tengah ${Integer.toHexString(p.getPixel(960, 540))} tepi ${Integer.toHexString(p.getPixel(560, 450))} kabar ${ui { model.notice?.good }}")
        assertEquals(1920, p.width); assertTrue(Color.red(p.getPixel(960, 540)) > 200 && Color.alpha(p.getPixel(960, 540)) > 200); assertEquals(0, Color.alpha(p.getPixel(560, 450)))
        val back = OpgFile(ins.targetContext, DesignStore(ins.targetContext), model.fonts).read(Uri.fromFile(opg))
        assertTrue(File(back.layers[0].imagePath!!).exists() && back.layers[0].chromaKey)
    }

    @Test fun fileRusak() {
        val files = OpgFile(ins.targetContext, DesignStore(ins.targetContext), model.fonts)
        val x = File(ins.targetContext.cacheDir, "x.opg"); x.writeText("bukan zip")
        try { files.read(Uri.fromFile(x)); fail() } catch (e: OpgException) { assertEquals(OpgProblem.NotOpg, e.problem) }
    }
}

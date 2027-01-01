package com.yuklive.app

import com.yuklive.app.core.graphics.GraphicFiles
import com.yuklive.app.core.settings.TransitionType
import com.yuklive.app.overlay.GraphicParts
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.Scene
import com.yuklive.app.overlay.Templates
import com.yuklive.app.overlay.grouped
import com.yuklive.app.overlay.palette
import com.yuklive.app.overlay.recolored
import com.yuklive.app.overlay.ungrouped
import com.yuklive.app.overlay.withParts
import com.yuklive.app.stream.gl.Hand
import com.yuklive.app.stream.gl.PullGate
import com.yuklive.app.stream.gl.SceneMix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphicTest {
    private val red = 0xFFE0322B.toInt()

    @Test fun `semua template punya nama, isi, dan tanda pengenal berbeda`() {
        assertEquals(Templates.All.size, Templates.All.map { it.id }.toSet().size)
        for (t in Templates.All) for (id in listOf(true, false)) {
            val layers = t.build(id)
            assertTrue(t.id, t.name(id).isNotBlank() && layers.isNotEmpty() && layers.all { it.name.isNotBlank() })
            val all = layers.flatMap { it.withParts }
            assertEquals(t.id, all.size, all.map { it.id }.toSet().size)
            layers.flatMap { it.parts }.forEach { assertTrue(t.id, it.type in GraphicParts) }
        }
    }

    @Test fun `digabung lalu dipecah kembali ke tempat semula`() {
        val a = OverlayLayer(type = LayerType.Text, name = "a", text = "x", x = 0.2f, y = 0.8f, scale = 1.5f)
        val b = OverlayLayer(type = LayerType.Shape, name = "b", x = 0.4f, y = 0.9f, w = 0.2f, h = 0.1f)
        val back = grouped("g", listOf(a, b), floatArrayOf(0.1f, 0.7f, 0.5f, 0.95f)).ungrouped()
        assertEquals(0.2f, back[0].x, 1e-4f)
        assertEquals(0.8f, back[0].y, 1e-4f)
        assertEquals(1.5f, back[0].scale, 1e-4f)
        assertEquals(0.4f, back[1].x, 1e-4f)
        assertEquals(0.2f, back[1].w, 1e-4f)
    }

    @Test fun `ganti warna mempertahankan kepekatan`() {
        val half = (red and 0xFFFFFF) or (0x80 shl 24)
        val g = OverlayLayer(type = LayerType.Graphic, name = "g", parts = listOf(OverlayLayer(type = LayerType.Shape, name = "", fillColor = half), OverlayLayer(type = LayerType.Text, name = "", textColor = red)))
        assertEquals(listOf(red), g.palette())
        val n = g.recolored(red, 0xFF0000FF.toInt())
        assertEquals(0x800000FF.toInt(), n.parts[0].fillColor)
        assertEquals(0xFF0000FF.toInt(), n.parts[1].textColor)
    }

    @Test fun `angka aneh dari file luar dirapikan`() {
        val l = GraphicFiles.clean(OverlayLayer(type = LayerType.Text, name = "", x = Float.NaN, scale = 900f, textSize = -1f, tiltY = 400f, mediaUri = "http://x"))
        assertEquals(0.5f, l.x, 0f)
        assertEquals(8f, l.scale, 0f)
        assertEquals(0.005f, l.textSize, 0f)
        assertEquals(80f, l.tiltY, 0f)
        assertEquals(null, l.mediaUri)
    }

    @Test fun `latar bergerak tiap template ada filenya`() {
        val dir = listOf(java.io.File("src/main/assets/bumper"), java.io.File("app/src/main/assets/bumper")).first { it.isDirectory }
        val used = Templates.All.mapNotNull { it.bumper }
        assertEquals(12, used.toSet().size)
        for (b in used) for (ext in listOf("mp4", "webp")) assertTrue("$b.$ext", java.io.File(dir, "$b.$ext").length() > 1_000)
    }

    @Test fun `satu tarikan T-Bar hanya satu perpindahan`() {
        val gate = PullGate()
        assertFalse(gate.opens(0f))
        assertTrue(gate.opens(0.1f))
        gate.spend()
        // Jari masih menahan di ujung setelah scene berpindah.
        assertFalse(gate.opens(1f))
        assertFalse(gate.opens(0.3f))
        gate.lifted()
        assertFalse(gate.opens(1f))
        assertTrue(gate.opens(0.1f))
    }

    @Test fun `T-Bar mengikuti jari, bukan jam`() {
        val a = Scene(name = "A")
        val hand = Hand()
        val mix = SceneMix(TransitionType.Fade, 500, a, Scene(name = "B"), hand = hand, asked = 1_000)
        mix.begin(1_000)
        hand.at = 0.4f
        assertEquals(0.4f, mix.at(90_000), 0f)
        assertFalse(mix.done(90_000))
        hand.done = true
        assertTrue(mix.done(90_000))
        assertEquals(1f, mix.at(90_000), 0f)
    }
}

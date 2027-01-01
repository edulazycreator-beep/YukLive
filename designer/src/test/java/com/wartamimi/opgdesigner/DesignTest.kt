package com.wartamimi.opgdesigner

import com.wartamimi.opgdesigner.core.Design
import com.wartamimi.opgdesigner.core.EditHistory
import com.wartamimi.opgdesigner.core.LayerAnim
import com.wartamimi.opgdesigner.core.LayerMotion
import com.wartamimi.opgdesigner.core.LayerType
import com.wartamimi.opgdesigner.core.OpgJson
import com.wartamimi.opgdesigner.core.OverlayLayer
import com.wartamimi.opgdesigner.core.ShapeKind
import com.wartamimi.opgdesigner.core.baked
import com.wartamimi.opgdesigner.core.paletteOf
import com.wartamimi.opgdesigner.core.recolored
import com.wartamimi.opgdesigner.core.tidyBox
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignTest {
    private val box = OverlayLayer(type = LayerType.Shape, name = "Latar", x = 0.3f, y = 0.8f, w = 0.4f, h = 0.2f, fillColor = 0xFF519D48.toInt(), shape = ShapeKind.Slant)
    private val text = OverlayLayer(type = LayerType.Text, name = "Nama", text = "Budi", x = 0.2f, y = 0.78f, w = 0.35f, align = -1, textSize = 0.05f, tiltY = 20f, depth = 0.03f)
    private val design = Design(name = "Nama narasumber", layers = listOf(box, text), animIn = LayerAnim.Slide, motion = LayerMotion.Float, tiltX = 8f)

    private fun roundTrip(d: Design, area: FloatArray) = OpgJson.readGraphic(JSONObject(JSONObject().put("graphic", OpgJson.write(d.packed(area))).toString()), d.name)

    @Test fun `isi tetap sama setelah disimpan dan dibuka lagi`() {
        val back = roundTrip(design, floatArrayOf(0.1f, 0.7f, 0.5f, 0.9f))
        assertEquals(design.name, back.name)
        assertEquals(LayerAnim.Slide, back.animIn)
        assertEquals(LayerMotion.Float, back.motion)
        assertEquals(8f, back.tiltX, 0f)
        assertEquals(2, back.layers.size)
        design.layers.zip(back.layers).forEach { (a, b) ->
            assertEquals(a.x, b.x, 1e-4f)
            assertEquals(a.y, b.y, 1e-4f)
            // Selain posisi, tanda pengenal, dan waktu mulai, semuanya persis sama.
            assertEquals(a, b.copy(id = a.id, x = a.x, y = a.y, timerStartedAt = a.timerStartedAt))
        }
    }

    @Test fun `rancangan tersimpan dibuka utuh, termasuk yang disembunyikan dan dikunci`() {
        val d = design.copy(layers = listOf(box.copy(visible = false), text.copy(locked = true, rotation = 12f)))
        assertEquals(d, OpgJson.readDesign(JSONObject(OpgJson.write(d).toString())))
    }

    @Test fun `yang disembunyikan tidak ikut diekspor`() =
        assertEquals(listOf("Nama"), design.edit(box.id) { it.copy(visible = false) }.packed(floatArrayOf(0f, 0f, 1f, 1f)).parts.map { it.name })

    @Test fun `bentuk sederhana dari dokumentasi bisa dibuka`() {
        val d = OpgJson.readGraphic(
            JSONObject(
                """{"box":[0.2,0.05,0.8,0.2],"layers":[
                {"type":"Shape","name":"Latar","x":0.5,"y":0.125,"w":0.6,"h":0.15,"fill":"#14080E","fill2":"#519D48"},
                {"type":"Text","name":"Judul","text":"Judul Acara","x":0.5,"y":0.125,"textSize":0.08,"textColor":"#80FFFFFF","w":0.5},
                {"type":"JenisBaru","x":0.1}]}""",
            ),
            "Judul",
        )
        assertEquals(2, d.layers.size)
        assertEquals(0xFF14080E.toInt(), d.layers[0].fillColor)
        assertEquals(0xFF519D48.toInt(), d.layers[0].fillColor2)
        assertEquals(0x80FFFFFF.toInt(), d.layers[1].textColor)
        assertEquals(0.125f, d.layers[1].y, 1e-6f)
    }

    @Test fun `angka yang aneh dipaksa ke rentang yang bisa digambar`() {
        val l = OpgJson.read(JSONObject("""{"type":"Text","x":99,"textSize":-3,"opacity":7,"align":5,"font":"anton","weight":5000}"""))!!
        assertEquals(2f, l.x, 0f)
        assertEquals(0.005f, l.textSize, 0f)
        assertEquals(1f, l.opacity, 0f)
        assertEquals(1, l.align)
        assertEquals(900, l.fontWeight)
        assertNull(OpgJson.read(JSONObject("""{"type":"Video"}""")))
    }

    @Test fun `skala dan putaran grafis diteruskan ke bagiannya`() {
        // Grafis diputar 90 derajat dan dua kali lebih besar: bagian di kanan tengahnya pindah ke bawah tengahnya.
        val part = OverlayLayer(type = LayerType.Shape, name = "", x = 0.5f + 0.9f / 16f, y = 0.5f, w = 0.1f, h = 0.1f)
        val d = Design.from(OverlayLayer(type = LayerType.Graphic, name = "", x = 0.5f, y = 0.4f, scale = 2f, rotation = 90f, parts = listOf(part)), "x")
        assertEquals(0.5f, d.layers[0].x, 1e-4f)
        assertEquals(0.4f + 1.8f / 9f, d.layers[0].y, 1e-4f)
        assertEquals(0.2f, d.layers[0].w, 1e-5f)
        assertEquals(90f, d.layers[0].rotation, 1e-3f)
    }

    @Test fun `skala teks dipindah ke ukuran huruf dan lebar terbesarnya`() {
        val t = text.copy(scale = 2f).baked()
        assertEquals(1f, t.scale, 0f)
        assertEquals(0.1f, t.textSize, 1e-6f)
        assertEquals(0.7f, t.w, 1e-6f)
        assertEquals(1f, text.copy(w = 1f, scale = 0.5f).baked().w, 0f)
    }

    @Test fun `grafis yang hampir selebar layar dijadikan selebar layar`() {
        assertEquals(listOf(0f, 0.8f, 1f, 1f), tidyBox(0.02f, 0.8f, 0.98f, 1.3f).toList())
        assertEquals(listOf(0.1f, 0.2f, 0.9f, 0.4f), tidyBox(0.1f, 0.2f, 0.9f, 0.4f).toList())
        // Di luar layar sama sekali: kotaknya tetap punya ukuran.
        tidyBox(1.2f, 1.2f, 1.5f, 1.5f).let { (l, t, r, b) -> assertTrue(l < r && t < b && r <= 1f && b <= 1f) }
    }

    @Test fun `urutan lapisan`() {
        assertEquals(listOf("Nama", "Latar"), design.move(box.id, 1).layers.map { it.name })
        assertEquals(design, design.move(box.id, -1))
        assertEquals(listOf("Nama", "Latar"), design.move(box.id, 99).layers.map { it.name })
    }

    @Test fun `ganti warna di semua lapisan, kepekatannya tetap`() {
        val green = 0xFF519D48.toInt()
        val blue = 0xFF1466E0.toInt()
        val layers = listOf(box, text.copy(textColor = 0x80519D48.toInt())).recolored(green, blue)
        assertEquals(blue, layers[0].fillColor)
        assertEquals(0x801466E0.toInt(), layers[1].textColor)
        assertFalse(green in paletteOf(layers))
    }

    @Test fun `satu geseran jari menjadi satu langkah Undo`() {
        val h = EditHistory()
        var d = design
        repeat(5) { i -> h.record(d, "geser", i * 20L); d = d.copy(opacity = i / 10f) }
        h.record(d, null, 200L)
        d = d.copy(name = "Baru")
        d = h.undo(d)!!
        assertEquals(design.name, d.name)
        d = h.undo(d)!!
        assertEquals(design, d)
        assertFalse(h.canUndo)
        assertEquals(0.4f, h.redo(d)!!.opacity, 0f)
    }
}

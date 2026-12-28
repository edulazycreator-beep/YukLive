package com.yuklive.app

import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.holding
import org.junit.Assert.assertEquals
import org.junit.Test

/** Foto dan video dengan bentuk apa pun di dalam kotak playlist tidak boleh gepeng. */
class PlaylistFitTest {
    private val frame = 16f / 9f
    private fun box(w: Float, h: Float, rotation: Float = 0f, fill: Boolean = false) =
        OverlayLayer(type = LayerType.Video, name = "Playlist", videoSource = SourceKind.Playlist, x = 0.5f, y = 0.5f, w = w, h = h, rotation = rotation, fill = fill)

    /** Bentuk gambar yang benar-benar terlihat di layar, setelah dipotong dan diputar. */
    private fun shape(l: OverlayLayer, picture: Float): Float {
        val seen = l.w * frame / l.h
        val upright = if (Math.round(l.rotation / 90f) % 2 != 0) 1 / seen else seen
        // Bagian gambar yang tampil harus diregangkan sama besar ke dua arah.
        return upright / (picture * (1 - l.cropL - l.cropR) / (1 - l.cropT - l.cropB))
    }

    @Test fun tidakGepeng() {
        for (picture in listOf(16f / 9f, 4f / 3f, 1f, 9f / 16f, 2.4f)) for (rotation in listOf(0f, 90f, 180f, 270f)) for (fill in listOf(false, true)) {
            for (l in listOf(box(1f, 1f, rotation, fill), box(0.5f, 0.5f, rotation, fill), box(0.3f, 0.9f, rotation, fill))) {
                assertEquals("$picture $rotation $fill ${l.w}x${l.h}", 1f, shape(l.holding(picture, frame), picture), 0.02f)
            }
        }
    }

    @Test fun penuhTidakMengubahKotak() {
        val l = box(0.5f, 0.5f, fill = true).holding(1f, frame)
        assertEquals(0.5f, l.w, 0f)
        assertEquals(0.5f, l.h, 0f)
        val whole = box(1f, 1f).holding(9f / 16f, frame)
        assertEquals(1f, whole.h, 0f)
        assertEquals((9f / 16f) / frame, whole.w, 0.001f)
    }
}

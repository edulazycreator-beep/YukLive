package com.yuklive.app

import com.yuklive.app.core.destination.Destination
import com.yuklive.app.core.destination.DestinationState
import com.yuklive.app.core.destination.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiLiveTest {
    private fun rtmp(id: String) = Destination(id, Platform.CustomRtmp, id, "rtmp://$id/live", "k")
    private val srt = Destination("srt", Platform.CustomSrt, "srt", "srt://host:9000", "")
    private val all = listOf(rtmp("a"), rtmp("b"), rtmp("c"), rtmp("d"), srt)
    private fun ids(s: DestinationState) = s.targets.map { it.id }

    @Test fun `tanpa beberapa platform hanya satu yang dituju`() {
        val s = DestinationState(all, "a", multi = false, alsoIds = setOf("b"))
        assertEquals(listOf("a"), ids(s))
        assertEquals(listOf("c"), ids(s.pick("c")))
    }

    @Test fun `paling banyak tiga dan paling sedikit satu`() {
        val s = DestinationState(all, "a", multi = true).pick("b").pick("c")
        assertEquals(listOf("a", "b", "c"), ids(s))
        assertFalse(s.canPick(all[3]))
        assertEquals(s, s.pick("d"))
        val one = s.pick("a").pick("b")
        assertEquals(listOf("c"), ids(one))
        assertEquals(listOf("c"), ids(one.pick("c")))
    }

    @Test fun `srt selalu menjadi yang utama`() {
        val s = DestinationState(all, "a", multi = true).pick("srt")
        assertEquals(listOf("srt", "a"), ids(s))
        assertTrue(s.canPick(all[1]))
    }
}

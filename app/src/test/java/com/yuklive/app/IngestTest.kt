package com.yuklive.app

import com.yuklive.app.core.destination.Destination
import com.yuklive.app.core.destination.Ingest
import com.yuklive.app.core.destination.Platform
import com.yuklive.app.core.destination.RoutePlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IngestTest {
    private val key = "abcd-1234-efgh-5678-ijkl"
    private val secure = "rtmps://a.rtmps.youtube.com:443/live2"
    private val plain = "rtmp://a.rtmp.youtube.com/live2"

    @Test fun keyYangDisalinBerantakan() {
        listOf(key, " $key\n", "Abcd-1234-efgh-5678-ijkl", "\u200B$key\u200B", "abcd-1234-efgh- 5678-ijkl", "$plain/$key", "$secure/$key", "/$key", "\"$key\"")
            .forEach { assertEquals(it, key, Ingest.cleanKey(it, secure)) }
        assertTrue(Ingest.looksLikeYoutubeKey(key))
        assertFalse(Ingest.looksLikeYoutubeKey("https://youtube.com"))
        assertFalse(Ingest.looksLikeYoutubeKey("rahasia"))
    }

    @Test fun keyPlatformLainTidakDiubah() {
        val fb = "FB-123456-0-AbCdEf?s_bl=1&s_psm=1&s_sw=0"
        assertEquals(fb, Ingest.cleanKey(" $fb ", "rtmps://live-api-s.facebook.com:443/rtmp"))
        assertEquals("live_123_AbC", Ingest.cleanKey("live_123_AbC", "rtmp://live.twitch.tv/app"))
        assertEquals("room/Kamera", Ingest.cleanKey("room/Kamera", "rtmp://192.168.1.5/live"))
    }

    @Test fun serverYoutubeYangSalahPasangan() {
        assertEquals(secure, Ingest.cleanServer("rtmp://a.rtmps.youtube.com:443/live2/"))
        assertEquals(secure, Ingest.cleanServer("rtmps://a.rtmps.youtube.com/live2"))
        assertEquals(secure, Ingest.cleanServer("rtmps://a.rtmps.youtube.com"))
        assertEquals(plain, Ingest.cleanServer("rtmps://a.rtmp.youtube.com:443/live2"))
        assertEquals("rtmp://live.twitch.tv/app", Ingest.cleanServer("rtmp://live.twitch.tv/app/"))
    }

    @Test fun jalurCadanganHanyaYoutube() {
        assertEquals(listOf("$secure/$key", "$plain/$key"), Ingest.routes(secure, key))
        assertEquals(listOf("$plain/$key", "$secure/$key"), Ingest.routes(plain, key))
        assertEquals(listOf("rtmp://live.twitch.tv/app/k"), Ingest.routes("rtmp://live.twitch.tv/app", "k"))
        val d = Destination(platform = Platform.YouTube, name = "YouTube", server = secure, streamKey = " $key ")
        assertEquals("$secure/$key", d.endpoint())
        assertEquals(2, d.routes().size)
        val srt = Destination(platform = Platform.CustomSrt, name = "SRT", server = "srt://1.2.3.4:9000", streamKey = "a b")
        assertEquals(listOf(srt.endpoint()), srt.routes())
        assertEquals("srt://1.2.3.4:9000?streamid=a b", srt.endpoint())
    }

    @Test fun pergantianJalur() {
        val p = RoutePlan(listOf("a", "b"))
        assertFalse(p.failed()); assertTrue(p.failed()); assertEquals("b", p.current)
        p.connected()
        assertFalse(p.failed()); assertEquals("b", p.current)
        assertTrue(p.failed()); assertEquals("a", p.current)
        val one = RoutePlan(listOf("a"))
        repeat(9) { assertFalse(one.failed()) }
    }
}

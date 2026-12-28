package com.yuklive.app.feature.studio

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.yuklive.app.core.device.DeviceStatus
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.*
import com.yuklive.app.stream.*
import com.yuklive.app.stream.gl.PreviewPerf
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukLiveTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val L = "in-rID-w859dp-h389dp-land-xxhdpi"
private const val P = "in-rID-w389dp-h859dp-port-xxhdpi"
private const val S = "in-rID-w640dp-h360dp-land-xhdpi"

@OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = L)
class ShotsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val cam = LayerDefaults.video(SourceKind.Camera, null, "Kamera HP")
    private val layers = listOf(cam, LayerDefaults.create(LayerType.Ticker, "Running text 1"), LayerDefaults.create(LayerType.Clock, "Jam/Timer 1").copy(locked = true),
        LayerDefaults.create(LayerType.Music, "Musik latar 1"), LayerDefaults.create(LayerType.Text, "Teks 1").copy(visible = false), LayerDefaults.create(LayerType.Image, "Gambar 1"))
    private val items = layers.map { SourceItem.Layer(it) }
    private val scenes = listOf(Scene(name = "Scene 1", layers = layers), Scene(name = "Wawancara"), Scene(name = "Penutup"))
    private val doc = OverlayDocument(scenes, scenes[0].id)
    private val idle = EngineState(settingsReady = true, device = DeviceStatus(11, 42f))
    private val live = idle.copy(phase = StreamPhase.Live, recording = true)
    private val labels = mapOf(DockTab.Scenes to "Scene", DockTab.Overlay to "Overlay", DockTab.Audio to "Audio", DockTab.Controls to "Kontrol")
    private val quick = QuickActions(true, {}, {})
    private val status: @Composable (OverlayLayer) -> String? = { if (it.type == LayerType.Video) "Belakang · 1080p · 30 fps" else null }

    private fun shot(name: String, content: @Composable () -> Unit) {
        rule.setContent { YukLiveTheme { Box(Modifier.fillMaxSize().background(YukColors.Black)) { content() } } }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(1200)
        captureScreenRoboImage("build/shots/$name.png")
    }

    @Composable private fun Bar(e: EngineState, easy: Boolean, stacked: Boolean) =
        if (easy) StudioStatusBar(e, StreamStats(), 754_000, {}, undo = true to false, stacked = stacked, onFullMode = {})
        else StudioStatusBar(e, StreamStats(), 754_000, {}, 2, {}, {}, false, {}, true, {}, true to false, {}, {}, {}, false, {}, PreviewPerf(fps = 30, frameMs = 2), stacked)

    @Composable private fun Chips() = SceneChips(scenes, scenes[0].id, scenes[0].id, false, false) {}

    @Composable private fun Easy(m: Modifier, q: QuickActions = quick) = EasyPanel(items, status, q, {}, {}, {}, {}, {}, {}, m)

    @Composable private fun Overlay(m: Modifier) = SourcesPanel("Overlay · Scene 1", items, items[1].key, status, null, {}, {}, { _, _ -> }, {}, {}, m)

    @Composable private fun Land(e: EngineState, easy: Boolean, w: Int, panel: @Composable ColumnScope.() -> Unit) = Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Bar(e, easy, false)
            Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF31505A)))
            Chips()
        }
        Column(Modifier.width(w.dp).fillMaxHeight()) { panel() }
    }

    @Test fun a1_mudah() = shot("a1_mudah") { Land(idle, true, 344) { Easy(Modifier.weight(1f).fillMaxWidth()); StudioFooter(idle, 0, {}, {}) } }
    @Test fun a2_lengkap_overlay() = shot("a2_lengkap_overlay") { Land(idle, false, 344) {
        DockTabs(DockTab.entries, DockTab.Overlay, {}, labels, collapseIcon = androidx.compose.material.icons.Icons.Outlined.let { dockIcon(DockTab.Audio) }, onToggleCollapse = {})
        Overlay(Modifier.weight(1f).fillMaxWidth()); StudioFooter(idle, 0, {}, {}, quick) } }
    @Test fun a3_lengkap_live() = shot("a3_lengkap_live") { Land(live, false, 344) {
        DockTabs(DockTab.entries, DockTab.Scenes, {}, labels)
        ScenesPanel(doc, scenes[0].id, false, true, {}, {}, {}, {}, {}, { _, _ -> }, Modifier.weight(1f).fillMaxWidth()); StudioFooter(live, 3_754_000, {}, {}, QuickActions(false, {}, {})) } }
    @Test fun a4_kontrol() = shot("a4_kontrol") { Land(idle, false, 344) {
        DockTabs(DockTab.entries, DockTab.Controls, {}, labels)
        ControlsPanel(idle, com.yuklive.app.core.destination.DestinationState(), false, {}, {}, {}, {}, {}, {}, {}, {}, modifier = Modifier.weight(1f).fillMaxWidth()); StudioFooter(idle, 0, {}, {}, quick) } }
    @Test fun a5_rel() = shot("a5_rel") { Row(Modifier.fillMaxSize()) { Column(Modifier.weight(1f)) { Bar(idle, false, false); Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF31505A))); Chips() }; CollapsedDockRail(idle, labels, {}, {}, {}) } }
    @Test fun a6_tambah() = shot("a6_tambah") { AddSourceSheet({ it == SourceKind.Camera }, {}, {}, {}, {}) }
    @Test fun a7_tambah_mudah() = shot("a7_tambah_mudah") { AddSourceSheet({ false }, {}, {}, {}, {}, simple = true) }
    @Test fun a8_panduan() = shot("a8_panduan") { StudioSheet("Cara memakai Studio", {}) { StudioGuideContent(true) {} } }

    @Config(sdk = [35], application = android.app.Application::class, qualifiers = S)
    @Test fun s1_kecil() = shot("s1_kecil") { Land(live, false, 280) { DockTabs(DockTab.entries, DockTab.Overlay, {}, labels, collapseIcon = dockIcon(DockTab.Audio), onToggleCollapse = {}); Overlay(Modifier.weight(1f).fillMaxWidth()); StudioFooter(live, 754_000, {}, {}, quick) } }

    @Config(sdk = [35], application = android.app.Application::class, qualifiers = P)
    @Test fun p1_mudah() = shot("p1_mudah") { Column { Bar(idle, true, true); Box(Modifier.fillMaxWidth().height(440.dp).background(Color(0xFF31505A))); Chips(); Easy(Modifier.weight(1f).fillMaxWidth()); StudioFooter(idle, 0, {}, {}) } }
    @Config(sdk = [35], application = android.app.Application::class, qualifiers = P)
    @Test fun p2_lengkap() = shot("p2_lengkap") { Column { Bar(live, false, true); Box(Modifier.fillMaxWidth().height(440.dp).background(Color(0xFF31505A))); Chips(); DockTabs(DockTab.entries, DockTab.Overlay, {}, labels, collapseIcon = dockIcon(DockTab.Audio), onToggleCollapse = {}); Overlay(Modifier.weight(1f).fillMaxWidth()); StudioFooter(live, 754_000, {}, {}, quick) } }
    @Config(sdk = [35], application = android.app.Application::class, qualifiers = P)
    @Test fun p3_tambah() = shot("p3_tambah") { AddSourceSheet({ it == SourceKind.Camera }, {}, {}, {}, {}) }
    @Test fun p4_pilihan() = shot("p4_pilihan") { Column(Modifier.width(310.dp)) { com.yuklive.app.ui.components.SegmentedPills(listOf("Landscape 16:9", "Portrait 9:16", "Keduanya"), 0, {}, wrap = true) } }

    @Test fun jam_tetap_di_dalam() {
        check(keepInside(972f, 180f, 1080f) == 900f)
        check(keepInside(500f, 180f, 1080f) == 500f)
        check(keepInside(20f, 180f, 1080f) == 180f)
        check(keepInside(900f, 700f, 1080f) == 540f)
        check(topUsed(mapOf("a" to 3, "b" to 5, "x" to 9), listOf("c", "a", "d"), listOf("a", "b", "c", "d"), 3) == listOf("b", "a", "c"))
        check(topUsed(emptyMap(), listOf("c", "a"), listOf("a", "b"), 4) == listOf("a"))
    }
}

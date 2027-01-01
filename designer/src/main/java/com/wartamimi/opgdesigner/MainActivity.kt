package com.wartamimi.opgdesigner

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.wartamimi.opgdesigner.ui.C
import com.wartamimi.opgdesigner.ui.DesignerTheme
import com.wartamimi.opgdesigner.ui.EditorScreen
import com.wartamimi.opgdesigner.ui.HomeScreen
import com.wartamimi.opgdesigner.ui.PreviewScreen
import com.wartamimi.opgdesigner.ui.T
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        // Bukan saat activity dibuat ulang: file yang sama jangan dibuka dua kali.
        if (savedInstanceState == null) openFile(intent)
        setContent {
            DesignerTheme {
                Box(Modifier.fillMaxSize().background(C.Ground)) {
                    if (model.design == null) HomeScreen(model) else if (model.previewing) PreviewScreen(model) else EditorScreen(model)
                    NoticeBar(Modifier.align(Alignment.BottomCenter))
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFile(intent)
    }

    override fun onStop() {
        model.flush()
        super.onStop()
    }

    /** File .opg yang dibuka dari pengelola file. */
    private fun openFile(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) intent.data?.let(model::import)
    }

    @Composable
    private fun NoticeBar(modifier: Modifier) {
        val now = model.notice
        var last by remember { mutableStateOf(now) }
        LaunchedEffect(now) {
            if (now == null) return@LaunchedEffect
            last = now
            delay(5_000)
            if (model.notice === now) model.notice = null
        }
        AnimatedVisibility(now != null, modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp), enter = fadeIn(), exit = fadeOut()) {
            (now ?: last)?.let {
                Text(
                    stringResource(it.text), Modifier.background(C.Surface).border(1.dp, if (it.good) C.Accent else C.Bad).padding(horizontal = 16.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = T.Small,
                )
            }
        }
    }
}

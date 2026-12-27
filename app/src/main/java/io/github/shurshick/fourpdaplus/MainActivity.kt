package io.github.shurshick.fourpdaplus

import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.compose.runtime.LaunchedEffect
import io.github.shurshick.fourpdaplus.ui.ScreenRotation
import android.view.KeyEvent
import android.webkit.WebView
import androidx.core.net.toUri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import io.github.shurshick.fourpdaplus.ui.LocalReading
import io.github.shurshick.fourpdaplus.ui.readingSettings
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.Site
import kotlinx.coroutines.flow.MutableStateFlow
import io.github.shurshick.fourpdaplus.ui.FourPdaTheme
import io.github.shurshick.fourpdaplus.ui.Shell
import io.github.shurshick.fourpdaplus.ui.ThemeChoice
import io.github.shurshick.fourpdaplus.ui.themeChoice
import io.github.shurshick.fourpdaplus.ui.writeTheme

class MainActivity : ComponentActivity() {
    internal var volumeReader: WebView? = null

    private fun volumeKey(code: Int) = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val view = volumeReader
        if (volumeKey(keyCode) && view != null && view.isShown && view.hasWindowFocus()) {
            val direction = if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) 1 else -1
            view.scrollBy(0, direction * view.height * 4 / 5)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        (volumeKey(keyCode) && volumeReader?.isShown == true) || super.onKeyUp(keyCode, event)

    private val incoming = MutableStateFlow<PageKey?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receiveLink(intent)
        enableEdgeToEdge()
        val app = application as FourPdaApp
        setContent {
            val theme by remember { preferences.themeChoice() }.collectAsStateWithLifecycle(null)
            val settings by remember { readingSettings() }.collectAsStateWithLifecycle(null)
            // Avoid drawing the system palette or a private history before preferences arrive.
            val choice = theme ?: return@setContent
            val reading = settings ?: return@setContent
            val dark = choice == ThemeChoice.Dark || choice == ThemeChoice.Amoled ||
                (choice == ThemeChoice.System && isSystemInDarkTheme())
            LaunchedEffect(reading.rotation) {
                val orientation = when (reading.rotation) {
                    ScreenRotation.Auto -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    ScreenRotation.Portrait -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    ScreenRotation.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
                if (requestedOrientation != orientation) requestedOrientation = orientation
            }
            SideEffect {
                val bars = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0x33000000)
                enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(0), navigationBarStyle = bars)
            }
            CompositionLocalProvider(LocalReading provides reading) {
                FourPdaTheme(dark, choice == ThemeChoice.Amoled) {
                    Shell(app, choice, onTheme = { preferences.writeTheme(it) }, openExternal = ::openExternal,
                        incoming = incoming, onIncomingHandled = { incoming.value = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveLink(intent)
    }

    private fun receiveLink(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val url = intent.dataString ?: return
        incoming.value = Site.link(Site.HOME, url)?.let(Site::destination)
    }

    private fun openExternal(url: String) {
        val uri = url.toUri()
        if (uri.scheme !in listOf("https", "http") || uri.host.isNullOrBlank()) return
        try {
            val view = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
            if (Site.link(Site.HOME, url)?.let(Site::destination) != null) {
                startActivity(Intent.createChooser(view, "Открыть в браузере")
                    .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(componentName)))
            } else startActivity(view)
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(this, "Браузер не найден", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

package io.github.shurshick.fourpdaplus

import android.content.Intent
import androidx.core.net.toUri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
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
    private val incoming = MutableStateFlow<PageKey?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receiveLink(intent)
        enableEdgeToEdge()
        val app = application as FourPdaApp
        setContent {
            val choice by remember { preferences.themeChoice() }.collectAsStateWithLifecycle(ThemeChoice.System)
            val dark = choice == ThemeChoice.Dark || choice == ThemeChoice.Amoled ||
                (choice == ThemeChoice.System && isSystemInDarkTheme())
            SideEffect {
                val bars = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0x33000000)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            FourPdaTheme(dark, choice == ThemeChoice.Amoled) {
                Shell(app, choice, onTheme = { preferences.writeTheme(it) }, openExternal = ::openExternal,
                    incoming = incoming, onIncomingHandled = { incoming.value = null })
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

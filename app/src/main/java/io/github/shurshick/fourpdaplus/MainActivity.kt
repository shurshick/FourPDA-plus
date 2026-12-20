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
import io.github.shurshick.fourpdaplus.ui.FourPdaTheme
import io.github.shurshick.fourpdaplus.ui.Shell
import io.github.shurshick.fourpdaplus.ui.ThemeChoice
import io.github.shurshick.fourpdaplus.ui.themeChoice
import io.github.shurshick.fourpdaplus.ui.writeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                Shell(app, choice, onTheme = { preferences.writeTheme(it) }, openExternal = ::openExternal)
            }
        }
    }

    private fun openExternal(url: String) {
        val uri = url.toUri()
        if (uri.scheme !in listOf("https", "http") || uri.host.isNullOrBlank()) return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(this, "Браузер не найден", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

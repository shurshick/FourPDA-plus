package io.github.shurshick.fourpdaplus.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

internal enum class ThemeChoice(val label: String) {
    System("Как в системе"), Light("Светлая"), Dark("Тёмная"), Amoled("AMOLED")
}

private val preference = stringPreferencesKey("theme")

internal fun DataStore<Preferences>.themeChoice() = data
    .map { values -> ThemeChoice.entries.firstOrNull { it.name == values[preference] } ?: ThemeChoice.System }
    .catch { error ->
        if (error is IOException) emit(ThemeChoice.System) else throw error
    }

internal suspend fun DataStore<Preferences>.writeTheme(choice: ThemeChoice) {
    edit { it[preference] = choice.name }
}

private val light = lightColorScheme(
    primary = Color(0xFF006A60),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFABF2E4),
    onPrimaryContainer = Color(0xFF003630),
    background = Color(0xFFF7FAF8),
    surface = Color(0xFFFCFEFD),
    onSurface = Color(0xFF152223),
    surfaceVariant = Color(0xFFE2EEEA),
    onSurfaceVariant = Color(0xFF415553),
    outline = Color(0xFF657773),
)
private val dark = darkColorScheme(
    primary = Color(0xFF87DCBE),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF114C40),
    onPrimaryContainer = Color(0xFFB5F1DC),
    background = Color(0xFF111918),
    surface = Color(0xFF172120),
    onSurface = Color(0xFFE5F1ED),
    surfaceVariant = Color(0xFF263734),
    onSurfaceVariant = Color(0xFFBFCFCB),
    outline = Color(0xFFA0B5AF),
)

@Composable
internal fun FourPdaTheme(useDark: Boolean, amoled: Boolean, content: @Composable () -> Unit) {
    val colors = when {
        amoled -> dark.copy(background = Color.Black, surface = Color.Black)
        useDark -> dark
        else -> light
    }
    MaterialTheme(colorScheme = colors, content = content)
}

package io.github.shurshick.fourpdaplus.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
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
    primary = Color(0xFF1D59B5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE8FF),
    onPrimaryContainer = Color(0xFF0A2E69),
    secondary = Color(0xFF42577A),
    secondaryContainer = Color(0xFFE4ECFA),
    onSecondaryContainer = Color(0xFF142D4D),
    background = Color(0xFFF7F9FC),
    surface = Color.White,
    surfaceVariant = Color(0xFFE9EEF6),
    onSurface = Color(0xFF161F30),
    onBackground = Color(0xFF161F30),
    onSurfaceVariant = Color(0xFF465469),
    outline = Color(0xFF6B788B),
    outlineVariant = Color(0xFFD8E0EC),
    surfaceDim = Color(0xFFE0E7F0),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F9FC),
    surfaceContainer = Color(0xFFEEF3FA),
    surfaceContainerHigh = Color(0xFFE8EFF8),
    surfaceContainerHighest = Color(0xFFE0E8F3),
)

private val dark = darkColorScheme(
    primary = Color(0xFFA7C7FF),
    onPrimary = Color(0xFF0D336D),
    primaryContainer = Color(0xFF213E68),
    onPrimaryContainer = Color(0xFFD3E3FF),
    secondary = Color(0xFFB9CBE8),
    secondaryContainer = Color(0xFF24354D),
    onSecondaryContainer = Color(0xFFD6E6FE),
    background = Color(0xFF10151E),
    surface = Color(0xFF141B26),
    surfaceVariant = Color(0xFF222D3C),
    onSurface = Color(0xFFE6EDF9),
    onBackground = Color(0xFFE6EDF9),
    onSurfaceVariant = Color(0xFFBECBDC),
    outline = Color(0xFF8493A7),
    outlineVariant = Color(0xFF303D50),
    surfaceDim = Color(0xFF10151E),
    surfaceBright = Color(0xFF303C4E),
    surfaceContainerLowest = Color(0xFF0E131A),
    surfaceContainerLow = Color(0xFF171E2A),
    surfaceContainer = Color(0xFF1B2533),
    surfaceContainerHigh = Color(0xFF222D3C),
    surfaceContainerHighest = Color(0xFF293548),
)

private val typography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 17.sp),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

@Composable
internal fun FourPdaTheme(useDark: Boolean, amoled: Boolean, content: @Composable () -> Unit) {
    val colors = when {
        amoled -> dark.copy(
            background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF080B10),
            surfaceContainer = Color(0xFF0E141E), surfaceContainerHigh = Color(0xFF131B28),
            surfaceContainerHighest = Color(0xFF1C2739), surfaceVariant = Color(0xFF131B28),
        )
        useDark -> dark
        else -> light
    }
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}

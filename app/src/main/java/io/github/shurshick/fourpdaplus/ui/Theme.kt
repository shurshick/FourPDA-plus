package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
    primary = Color(0xFF006C72),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFF1EC),
    onPrimaryContainer = Color(0xFF00464C),
    secondary = Color(0xFF42577A),
    secondaryContainer = Color(0xFFE4ECFA),
    onSecondaryContainer = Color(0xFF142D4D),
    background = Color(0xFFF3F2FA),
    surface = Color.White,
    surfaceVariant = Color(0xFFE9EEF6),
    onSurface = Color(0xFF1B1930),
    onBackground = Color(0xFF1B1930),
    onSurfaceVariant = Color(0xFF686478),
    outline = Color(0xFF6B788B),
    outlineVariant = Color(0xFFE4E1F1),
    surfaceDim = Color(0xFFE0E7F0),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F6FD),
    surfaceContainer = Color(0xFFECEAF6),
    surfaceContainerHigh = Color(0xFFE8E4F6),
    surfaceContainerHighest = Color(0xFFE0E8F3),
)

private val dark = darkColorScheme(
    primary = Color(0xFF62DAC7),
    onPrimary = Color(0xFF003D40),
    primaryContainer = Color(0xFF164546),
    onPrimaryContainer = Color(0xFFC3F8EF),
    secondary = Color(0xFFB9CBE8),
    secondaryContainer = Color(0xFF24354D),
    onSecondaryContainer = Color(0xFFD6E6FE),
    background = Color(0xFF111019),
    surface = Color(0xFF1C1B29),
    surfaceVariant = Color(0xFF292737),
    onSurface = Color(0xFFECF3F6),
    onBackground = Color(0xFFECF3F6),
    onSurfaceVariant = Color(0xFFAEB9CA),
    outline = Color(0xFF8493A7),
    outlineVariant = Color(0xFF353344),
    surfaceDim = Color(0xFF10151E),
    surfaceBright = Color(0xFF303C4E),
    surfaceContainerLowest = Color(0xFF0E131A),
    surfaceContainerLow = Color(0xFF171E2A),
    surfaceContainer = Color(0xFF1B2533),
    surfaceContainerHigh = Color(0xFF292737),
    surfaceContainerHighest = Color(0xFF293548),
)

@Composable
internal fun formColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = .58f),
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    focusedContainerColor = MaterialTheme.colorScheme.surface,
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(9.dp),
    medium = RoundedCornerShape(13.dp), large = RoundedCornerShape(14.dp), extraLarge = RoundedCornerShape(20.dp),
)

private val typography = Typography(
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(letterSpacing = (-0.4).sp, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, letterSpacing = (-0.15).sp, fontWeight = FontWeight.Medium),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 17.sp),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

@Composable
internal fun FourPdaTheme(useDark: Boolean, amoled: Boolean, content: @Composable () -> Unit) {
    val colors = when {
        amoled -> dark.copy(
            background = Color.Black, surface = Color(0xFF101017), surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF080B10),
            surfaceContainer = Color(0xFF191823), surfaceContainerHigh = Color(0xFF211E30),
            surfaceContainerHighest = Color(0xFF222936), surfaceVariant = Color(0xFF211E30),
        )
        useDark -> dark
        else -> light
    }
    val darkInk = useDark || amoled
    val scheme = when (LocalReading.current.accent) {
        Accent.Teal -> colors
        Accent.Blue -> if (darkInk) colors.copy(primary = Color(0xFF98BAFF), onPrimary = Color(0xFF062C61),
            primaryContainer = Color(0xFF203A65), onPrimaryContainer = Color(0xFFE0EEFF))
        else colors.copy(primary = Color(0xFF164FCC), primaryContainer = Color(0xFFDEE9FF), onPrimaryContainer = Color(0xFF103A7A))
        Accent.Purple -> if (darkInk) colors.copy(primary = Color(0xFFC4B6FF), onPrimary = Color(0xFF211355),
            primaryContainer = Color(0xFF3C3069), onPrimaryContainer = Color(0xFFECE7FF))
        else colors.copy(primary = Color(0xFF5636C5), primaryContainer = Color(0xFFEBE6FF), onPrimaryContainer = Color(0xFF4026A4))
        Accent.Amber -> if (darkInk) colors.copy(primary = Color(0xFFFFBC70), onPrimary = Color(0xFF422200),
            primaryContainer = Color(0xFF603609), onPrimaryContainer = Color(0xFFFFE9CF))
        else colors.copy(primary = Color(0xFF904500), primaryContainer = Color(0xFFFFE5C9), onPrimaryContainer = Color(0xFF5F3000))
    }
    MaterialTheme(shapes = shapes, colorScheme = scheme, typography = typography, content = content)
}

@Composable
internal fun spaceColor(): Color {
    val amoled = MaterialTheme.colorScheme.background == Color.Black
    return when (LocalReading.current.accent) {
        Accent.Purple -> Color(if (amoled) 0xFF302379 else 0xFF4933B6)
        Accent.Blue -> Color(if (amoled) 0xFF163779 else 0xFF244BB1)
        Accent.Teal -> Color(if (amoled) 0xFF05403F else 0xFF00625D)
        Accent.Amber -> Color(if (amoled) 0xFF622C10 else 0xFF92400B)
    }
}

private val lightTiles = listOf(0xFFD1F2DE, 0xFFFFDFC5, 0xFFDCD6FC, 0xFFD6E8FE)
private val darkTiles = listOf(0xFF12392F, 0xFF42291E, 0xFF302952, 0xFF192F4E)

@Composable
internal fun tileColor(index: Int) = Color(
    (if (MaterialTheme.colorScheme.surface.luminance() < .4f) darkTiles else lightTiles)[index % 4]
)

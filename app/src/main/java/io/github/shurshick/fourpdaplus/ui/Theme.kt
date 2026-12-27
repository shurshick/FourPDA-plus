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
    background = Color(0xFFF3F6F7),
    surface = Color.White,
    surfaceVariant = Color(0xFFE9EEF6),
    onSurface = Color(0xFF132331),
    onBackground = Color(0xFF132331),
    onSurfaceVariant = Color(0xFF50616B),
    outline = Color(0xFF6B788B),
    outlineVariant = Color(0xFFDFE7EA),
    surfaceDim = Color(0xFFE0E7F0),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F9FC),
    surfaceContainer = Color(0xFFEEF3FA),
    surfaceContainerHigh = Color(0xFFE6F0F1),
    surfaceContainerHighest = Color(0xFFE0E8F3),
)

private val dark = darkColorScheme(
    primary = Color(0xFF6DE1D3),
    onPrimary = Color(0xFF003D40),
    primaryContainer = Color(0xFF164546),
    onPrimaryContainer = Color(0xFFC3F8EF),
    secondary = Color(0xFFB9CBE8),
    secondaryContainer = Color(0xFF24354D),
    onSecondaryContainer = Color(0xFFD6E6FE),
    background = Color(0xFF0E151E),
    surface = Color(0xFF16212B),
    surfaceVariant = Color(0xFF1D3039),
    onSurface = Color(0xFFECF3F6),
    onBackground = Color(0xFFECF3F6),
    onSurfaceVariant = Color(0xFFA8BAC6),
    outline = Color(0xFF8493A7),
    outlineVariant = Color(0xFF2A3741),
    surfaceDim = Color(0xFF10151E),
    surfaceBright = Color(0xFF303C4E),
    surfaceContainerLowest = Color(0xFF0E131A),
    surfaceContainerLow = Color(0xFF171E2A),
    surfaceContainer = Color(0xFF1B2533),
    surfaceContainerHigh = Color(0xFF1D3039),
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
    medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(14.dp), extraLarge = RoundedCornerShape(18.dp),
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
            background = Color.Black, surface = Color(0xFF0D1319), surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF080B10),
            surfaceContainer = Color(0xFF10191F), surfaceContainerHigh = Color(0xFF14242B),
            surfaceContainerHighest = Color(0xFF1D2B32), surfaceVariant = Color(0xFF14242B),
        )
        useDark -> dark
        else -> light
    }
    val darkInk = useDark || amoled
    val scheme = when (LocalReading.current.accent) {
        Accent.Teal -> colors
        Accent.Blue -> if (darkInk) colors.copy(primary = Color(0xFFA8CAFF), onPrimary = Color(0xFF062C61),
            primaryContainer = Color(0xFF1F4170), onPrimaryContainer = Color(0xFFE0EEFF))
        else colors.copy(primary = Color(0xFF174EAC), primaryContainer = Color(0xFFDBE8FF), onPrimaryContainer = Color(0xFF103A7A))
        Accent.Purple -> if (darkInk) colors.copy(primary = Color(0xFFD4B6FF), onPrimary = Color(0xFF301252),
            primaryContainer = Color(0xFF492B68), onPrimaryContainer = Color(0xFFF0E1FF))
        else colors.copy(primary = Color(0xFF6635A1), primaryContainer = Color(0xFFEFE1FF), onPrimaryContainer = Color(0xFF401776))
        Accent.Amber -> if (darkInk) colors.copy(primary = Color(0xFFFFBC70), onPrimary = Color(0xFF422200),
            primaryContainer = Color(0xFF603609), onPrimaryContainer = Color(0xFFFFE9CF))
        else colors.copy(primary = Color(0xFF904500), primaryContainer = Color(0xFFFFE5C9), onPrimaryContainer = Color(0xFF5F3000))
    }
    MaterialTheme(shapes = shapes, colorScheme = scheme, typography = typography, content = content)
}

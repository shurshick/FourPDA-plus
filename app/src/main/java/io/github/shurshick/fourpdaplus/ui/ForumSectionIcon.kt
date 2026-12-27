package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.ForumSection

@Composable
internal fun ForumSectionIcon(section: ForumSection) {
    val glyph = when (section.id) {
        "200" -> R.drawable.category_admin
        "281" -> R.drawable.category_android
        "295" -> R.drawable.category_phone
        "442" -> R.drawable.category_layers
        "103" -> R.drawable.category_media
        "763" -> R.drawable.category_watch
        "202" -> R.drawable.category_devices
        "607" -> R.drawable.category_computer
        "236" -> R.drawable.category_navigation
        "203" -> R.drawable.category_more
        "256" -> R.drawable.category_market
        else -> R.drawable.category_folder
    }
    SectionGlyph(glyph, section.iconUrl.takeIf { section.parent != null })
}

@Composable
internal fun SectionGlyph(glyph: Int, url: String? = null) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.4f
    val ink = when (glyph) {
        R.drawable.category_android -> if (dark) Color(0xFF8CDB91) else Color(0xFF23723D)
        R.drawable.category_layers, R.drawable.ic_palette, R.drawable.ic_favorites ->
            if (dark) Color(0xFFC6AEFF) else Color(0xFF6644AF)
        R.drawable.category_media, R.drawable.category_market, R.drawable.ic_notify ->
            if (dark) Color(0xFFFFAC91) else Color(0xFFB04626)
        R.drawable.category_computer, R.drawable.category_admin, R.drawable.ic_account, R.drawable.ic_note ->
            if (dark) Color(0xFF94BFFF) else Color(0xFF305EAD)
        R.drawable.category_phone -> colors.onSurface
        else -> colors.primary
    }
    val fallback = painterResource(glyph)
    Box(Modifier.size(40.dp).background(ink.copy(alpha = if (dark) .15f else .09f), MaterialTheme.shapes.medium),
        contentAlignment = Alignment.Center) {
        if (url == null) Icon(fallback, null, Modifier.size(24.dp), tint = ink)
        else AsyncImage(url, null, modifier = Modifier.size(28.dp),
            placeholder = fallback, error = fallback, contentScale = ContentScale.Fit)
    }
}

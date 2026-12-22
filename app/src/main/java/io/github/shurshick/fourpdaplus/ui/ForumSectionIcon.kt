package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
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
    val fallback = painterResource(glyph)
    Box(
        Modifier.size(36.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center,
    ) {
        val url = section.iconUrl
        if (section.parent == null || url == null) Icon(fallback, null, Modifier.size(23.dp), tint = MaterialTheme.colorScheme.primary)
        else AsyncImage(
            model = url, contentDescription = null, modifier = Modifier.size(26.dp),
            placeholder = fallback, error = fallback, contentScale = ContentScale.Fit,
        )
    }
}

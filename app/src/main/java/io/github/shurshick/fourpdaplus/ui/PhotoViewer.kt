package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import io.github.shurshick.fourpdaplus.R
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun previewableImage(link: String): Boolean {
    val url = link.toHttpUrlOrNull() ?: return false
    return url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
        (url.host == "4pda.to" || url.host.endsWith(".4pda.to") || url.host.endsWith(".4pda.ws")) &&
        url.pathSegments.last().substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg", "webp", "gif", "avif")
}

@Composable
internal fun PhotoViewer(url: String, close: () -> Unit, follow: () -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    val transform = rememberTransformableState { centroid, scale, pan, _ ->
        val oldZoom = zoom
        zoom = (zoom * scale).coerceIn(1f, 6f)
        val center = Offset(size.width / 2f, size.height / 2f)
        val anchor = if (centroid == Offset.Unspecified) Offset.Zero else centroid - center
        val shifted = (offset - anchor) * (zoom / oldZoom) + anchor + pan
        val x = size.width * (zoom - 1) / 2
        val y = size.height * (zoom - 1) / 2
        offset = Offset(shifted.x.coerceIn(-x, x), shifted.y.coerceIn(-y, y))
    }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            AsyncImage(model = url, contentDescription = "Изображение",
                modifier = Modifier.fillMaxSize().onSizeChanged { size = it }
                    .pointerInput(Unit) { detectTapGestures(onDoubleTap = {
                        zoom = if (zoom == 1f) 2.5f else 1f
                        offset = Offset.Zero
                    }) }.transformable(transform)
                    .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y },
                onSuccess = { loading = false }, onError = { loading = false; failed = true })
            if (loading) CircularProgressIndicator()
            if (failed) Text("Предпросмотр недоступен", color = Color.White)
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha = .7f)),
                horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = close) { Icon(painterResource(R.drawable.ic_close), "Закрыть фото", tint = Color.White) }
                TextButton(onClick = follow) {
                    Text(if (url.contains("/forum/dl/post/")) "Скачать" else "В браузере", color = Color.White)
                }
            }
        }
    }
}

package io.github.shurshick.fourpdaplus.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by remember(url) { mutableStateOf<coil3.Image?>(null) }
    var exporting by remember { mutableStateOf(false) }
    fun export(destination: Uri?) {
        val source = image ?: return
        if (exporting) return
        exporting = true
        scope.launch {
            try {
                val share = withContext(Dispatchers.IO) {
                    val file = if (destination == null) {
                        val folder = File(context.cacheDir, "shared-images").apply { mkdirs() }
                        val cutoff = System.currentTimeMillis() - 86_400_000
                        folder.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
                        File.createTempFile("FourPDA-", ".png", folder)
                    } else null
                    val output = file?.outputStream() ?: context.contentResolver.openOutputStream(requireNotNull(destination))
                        ?: throw IOException()
                    output.use { if (!source.toBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException() }
                    file?.let { FileProvider.getUriForFile(context, context.packageName + ".images", it) }
                }
                if (share != null) {
                    val intent = Intent(Intent.ACTION_SEND).setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, share).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(intent, "Поделиться изображением"))
                } else Toast.makeText(context, "Изображение сохранено", Toast.LENGTH_SHORT).show()
            } catch (_: IOException) {
                Toast.makeText(context, "Не удалось записать изображение", Toast.LENGTH_SHORT).show()
            } catch (_: SecurityException) {
                Toast.makeText(context, "Нет доступа к файлу", Toast.LENGTH_SHORT).show()
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(context, "Нет приложения для отправки", Toast.LENGTH_SHORT).show()
            } finally { exporting = false }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) export(uri)
    }
    val request = remember(url) { ImageRequest.Builder(context).data(url).allowHardware(false).build() }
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
            AsyncImage(model = request, contentDescription = "Изображение",
                modifier = Modifier.fillMaxSize().onSizeChanged { size = it }
                    .pointerInput(Unit) { detectTapGestures(onDoubleTap = {
                        zoom = if (zoom == 1f) 2.5f else 1f
                        offset = Offset.Zero
                    }) }.transformable(transform)
                    .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y },
                onSuccess = { image = it.result.image; loading = false }, onError = { loading = false; failed = true })
            if (loading) CircularProgressIndicator()
            if (failed) Text("Предпросмотр недоступен", color = Color.White)
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha = .7f)),
                horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = close) { Icon(painterResource(R.drawable.ic_close), "Закрыть фото", tint = Color.White) }
                if (image != null) {
                    IconButton(enabled = !exporting, onClick = {
                        try { save.launch("FourPDA.png") } catch (_: android.content.ActivityNotFoundException) {
                            Toast.makeText(context, "Выбор файла недоступен", Toast.LENGTH_SHORT).show()
                        }
                    }) { Icon(painterResource(R.drawable.ic_offline), "Сохранить копию PNG", tint = Color.White) }
                    IconButton(enabled = !exporting, onClick = { export(null) }) {
                        Icon(painterResource(R.drawable.ic_send), "Поделиться изображением", tint = Color.White)
                    }
                }
                TextButton(onClick = follow) {
                    Text(if (url.contains("/forum/dl/post/")) "Скачать" else "В браузере", color = Color.White)
                }
            }
        }
    }
}

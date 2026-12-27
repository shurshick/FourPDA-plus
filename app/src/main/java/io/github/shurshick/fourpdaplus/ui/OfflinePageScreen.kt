package io.github.shurshick.fourpdaplus.ui

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.net.Uri
import androidx.core.net.toUri
import io.github.shurshick.fourpdaplus.preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.key
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import io.github.shurshick.fourpdaplus.R
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.buffer
import okio.source

private const val MAX_OFFLINE_PAGE = 16L * 1024 * 1024

@Composable
internal fun OfflinePageScreen(owner: String, openLink: (String) -> Unit) = key(owner) {
    val context = LocalContext.current
    var file by rememberSaveable { mutableStateOf<Uri?>(null) }
    var openAttempt by rememberSaveable { mutableIntStateOf(0) }
    var pickerUnavailable by rememberSaveable { mutableStateOf(false) }
    val link by rememberUpdatedState(openLink)
    val chooseFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            file = uri
            openAttempt++
        }
    }
    val result by produceState<Result<String>?>(initialValue = null, file, openAttempt) {
        value = null
        file?.let { uri ->
            value = withContext(Dispatchers.IO) {
                try {
                    Result.success(readOfflinePage(context.contentResolver, uri))
                } catch (error: IOException) {
                    Result.failure(error)
                } catch (error: SecurityException) {
                    Result.failure(error)
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        androidx.compose.material3.FilledTonalButton(shape = MaterialTheme.shapes.medium, onClick = {
            pickerUnavailable = false
            try {
                chooseFile.launch(arrayOf("text/html"))
            } catch (_: ActivityNotFoundException) {
                pickerUnavailable = true
            }
        }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text("Открыть HTML")
        }
        val document = result?.getOrNull()
        when {
            document != null -> AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = {
                    WebView(it).apply {
                        settings.javaScriptEnabled = false
                        settings.allowContentAccess = false
                        settings.allowFileAccess = false
                        settings.blockNetworkLoads = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val url = request.url
                                if (url.scheme == "about" && url.schemeSpecificPart == "blank" && url.fragment != null) return false
                                if (request.isForMainFrame && request.hasGesture() && url.scheme in setOf("http", "https")) {
                                    link(url.toString())
                                }
                                return true
                            }
                        }
                    }
                },
                update = {
                    if (it.tag != document) {
                        it.tag = document
                        it.loadDataWithBaseURL(null, document, "text/html", "UTF-8", null)
                    }
                },
                onRelease = { it.destroy() },
            )
            file != null && result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> {
                val message = when {
                    pickerUnavailable -> "Выбор файла недоступен"
                    result?.isFailure == true -> "Не удалось открыть HTML-файл"
                    else -> "Выбери страницу, сохранённую из меню темы или статьи."
                }
                Text(message, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val library = remember(owner) { context.preferences.data.map { prefs ->
                    prefs[offlineKey(owner)].orEmpty().lines().filter { it.contains(' ') }
                }.catch { if (it is IOException) emit(emptyList()) else throw it } }
                val entries by library.collectAsStateWithLifecycle(emptyList())
                val scope = rememberCoroutineScope()
                LazyColumn {
                    items(entries, key = { it.substringBefore(' ') }) { line ->
                        val uri = line.substringBefore(' ').toUri()
                        Row {
                            TextButton(onClick = { file = uri; openAttempt++ }, modifier = Modifier.weight(1f)) {
                                Text(line.substringAfter(' '), Modifier.fillMaxWidth())
                            }
                            IconButton(onClick = { scope.launch {
                                try {
                                    context.preferences.edit { prefs ->
                                        val k = offlineKey(owner)
                                        prefs[k] = prefs[k].orEmpty().lines().filterNot { it == line }.joinToString("\n")
                                    }
                                } catch (_: IOException) {
                                    android.widget.Toast.makeText(context, "Не удалось изменить список", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            } }) { Icon(painterResource(R.drawable.ic_close), "Убрать из списка, оставить файл") }
                        }
                    }
                }
            }
        }
    }
}

private fun readOfflinePage(resolver: ContentResolver, uri: Uri): String {
    val input = resolver.openInputStream(uri) ?: throw IOException("Missing document")
    return input.source().buffer().use { source ->
        if (source.request(MAX_OFFLINE_PAGE + 1)) throw IOException("HTML document is too large")
        source.readUtf8().takeIf(String::isNotBlank) ?: throw IOException("Empty HTML document")
    }
}

private fun offlineKey(owner: String) = stringPreferencesKey("offline.$owner")

internal suspend fun indexOffline(context: android.content.Context, owner: String, uri: Uri, name: String) {
    try {
        withContext(Dispatchers.IO) {
            context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.preferences.edit { prefs ->
            val key = offlineKey(owner)
            val others = prefs[key].orEmpty().lines().filter { it.isNotBlank() && it.substringBefore(' ') != uri.toString() }
            val title = name.lineSequence().joinToString(" ").take(256)
            prefs[key] = (listOf("$uri $title") + others).take(50).joinToString("\n")
        }
    } catch (_: SecurityException) {
        // Some providers only grant temporary access. The exported file remains available via SAF.
    } catch (_: IOException) {
        // Failure to index must not invalidate an already completed export.
    }
}

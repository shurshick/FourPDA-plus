package io.github.shurshick.fourpdaplus.ui

import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.shurshick.fourpdaplus.data.Entry
import io.github.shurshick.fourpdaplus.data.FailureReason
import io.github.shurshick.fourpdaplus.data.LoadFailure
import io.github.shurshick.fourpdaplus.data.Page
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.Site
import io.github.shurshick.fourpdaplus.data.Attachment
import io.github.shurshick.fourpdaplus.data.attachmentLink
import io.github.shurshick.fourpdaplus.data.topicId
import org.jsoup.nodes.Entities

@Composable
internal fun PageScreen(
    viewModel: PageViewModel,
    key: PageKey,
    navigate: (PageKey) -> Unit,
    openExternal: (String) -> Unit,
    openAttachments: (String) -> Unit,
    openFile: (Attachment) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val browser = { openExternal(key.url) }
    Column(Modifier.fillMaxSize()) {
        if (state.loading && state.value == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Загружаем страницу", Modifier.padding(20.dp))
        }
        val failure = state.failure
        if (failure != null) Failure(failure, state.fromCache, viewModel::refresh, browser)
        when (val content = state.value) {
            is Page.Listing -> LazyColumn {
                item {
                    if (key != Site.allNews && content.title.isNotBlank()) Title(content.title)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = viewModel::refresh, enabled = !state.loading) {
                            Text(if (state.loading) "Обновляем…" else "Обновить")
                        }
                    }
                }
                items(content.entries, key = { it.key.url }) { entry ->
                    EntryRow(entry) { navigate(entry.key) }
                }
                content.next?.let { next ->
                    item {
                        TextButton(onClick = { navigate(next) }, Modifier.padding(12.dp)) { Text("Следующая страница") }
                    }
                }
            }
            is Page.Reader -> {
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = viewModel::refresh, enabled = !state.loading) {
                        Text(if (state.loading) "Обновляем…" else "Обновить")
                    }
                    topicId(key.url)?.let { id -> TextButton(onClick = { openAttachments(id) }) { Text("Вложения") } }
                    TextButton(onClick = browser) { Text("В браузере") }
                }
                Reader(
                    content, key,
                    { link ->
                        val file = attachmentLink(key.url, link, "")
                        val destination = Site.link(key.url, link)?.let(Site::destination)
                        when {
                            file != null -> openFile(file)
                            destination != null -> navigate(destination)
                            else -> openExternal(link)
                        }
                    },
                    Modifier.weight(1f).fillMaxWidth(),
                )
                if (content.previous != null || content.next != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { content.previous?.let(navigate) }, enabled = content.previous != null) {
                            Text("Назад")
                        }
                        content.pageNumber?.let { Text(it) }
                        TextButton(onClick = { content.next?.let(navigate) }, enabled = content.next != null) {
                            Text("Дальше")
                        }
                    }
                }
            }
            null -> Unit
        }
    }
}

@Composable
internal fun Title(text: String) {
    Text(
        text,
        Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun EntryRow(item: Entry, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val background = if (item.unread) colors.primaryContainer else colors.background
    val foreground = if (item.unread) colors.onPrimaryContainer else colors.onSurface
    Box(
        Modifier.fillMaxWidth().background(background).clickable(role = Role.Button, onClick = open)
            .semantics { if (item.unread) stateDescription = "Есть новые сообщения" },
    ) {
        if (item.unread) {
            Spacer(Modifier.align(Alignment.CenterStart).padding(start = 5.dp)
                .height(28.dp).fillMaxWidth(0.009f).background(colors.primary))
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            if (item.image != null) {
                AsyncImage(item.image, null, Modifier.fillMaxWidth().height(160.dp), contentScale = ContentScale.Crop)
                Spacer(Modifier.height(10.dp))
            }
            val eyebrow = listOf(item.category, item.metadata).filter { it.isNotBlank() }.joinToString(" · ")
            if (eyebrow.isNotBlank()) Text(eyebrow, color = if (item.unread) foreground else colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium)
            Text(
                item.title,
                color = foreground,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = if (item.unread) FontWeight.ExtraBold else FontWeight.SemiBold,
            )
            if (item.summary.isNotBlank()) Text(item.summary, Modifier.padding(top = 5.dp), color = foreground,
                style = MaterialTheme.typography.bodyMedium)
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 20.dp))
}

@Composable
internal fun Failure(failure: LoadFailure, cached: Boolean, retry: () -> Unit, browser: () -> Unit) {
    val title = when (failure.reason) {
        FailureReason.Challenge -> "4PDA запрашивает проверку браузера"
        FailureReason.Forbidden -> "4PDA отказал в доступе"
        FailureReason.Http -> "4PDA ответил ошибкой"
        FailureReason.Dns -> "Не удалось найти адрес 4PDA"
        FailureReason.Tls -> "Ошибка защищённого соединения"
        FailureReason.Timeout -> "4PDA не ответил вовремя"
        FailureReason.Connection -> "Не удалось подключиться к 4PDA"
        FailureReason.Unexpected -> "Получена неожиданная страница"
        FailureReason.Storage -> "Не удалось сохранить страницу в кеш"
    }
    val detail = listOfNotNull(
        failure.httpCode?.let { "HTTP $it" },
        failure.millis.takeIf { it > 0 }?.let { "$it мс" },
        if (cached) "Показана сохранённая страница" else null,
    ).joinToString(" · ")
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (detail.isNotBlank()) Text(detail, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = retry) { Text("Повторить") }
            TextButton(onClick = browser) { Text("В браузере") }
        }
    }
}

@Composable
private fun Reader(page: Page.Reader, key: PageKey, onLink: (String) -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val background = colors.background.toArgb()
    val text = colors.onBackground.toArgb()
    val link = colors.primary.toArgb()
    val html = """
        <!doctype html><html lang="ru"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https:; style-src 'unsafe-inline'; form-action 'none'">
        <style>
        body { margin: 0 auto; padding: 16px 20px 30px; max-width: 70ch; font: 1rem/1.6 sans-serif;
          background: ${background.css()}; color: ${text.css()}; overflow-wrap: anywhere }
        h1 { font-size: 1.65rem; line-height: 1.18 } a { color: ${link.css()} }
        img, table { max-width: 100% } img { height: auto } pre { white-space: pre-wrap }
        section { margin: 12px 0; padding: 12px 0; border-top: 1px solid ${link.css()} }
        header { font-weight: bold } blockquote { margin-left: 0; border-left: 3px solid ${link.css()}; padding-left: 12px }
        </style></head><body><h1>${Entities.escape(page.title)}</h1>${page.html}</body></html>
    """.trimIndent()
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
        },
        modifier = modifier,
        onRelease = { it.destroy() },
        update = { view ->
            view.setBackgroundColor(background)
            view.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.isForMainFrame) onLink(request.url.toString())
                    return true
                }
            }
            if (view.tag != html) {
                view.tag = html
                view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", key.url)
            }
        },
    )
}

private fun Int.css(): String = "#" + (this and 0xFFFFFF).toString(16).padStart(6, '0')

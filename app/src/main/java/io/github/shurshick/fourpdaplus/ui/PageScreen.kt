package io.github.shurshick.fourpdaplus.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.Entry
import io.github.shurshick.fourpdaplus.data.FailureReason
import io.github.shurshick.fourpdaplus.data.LoadFailure
import io.github.shurshick.fourpdaplus.data.ListingOptions
import io.github.shurshick.fourpdaplus.data.TopicOrder
import io.github.shurshick.fourpdaplus.data.TopicFilter
import io.github.shurshick.fourpdaplus.data.PageKind
import io.github.shurshick.fourpdaplus.data.ComposerTarget
import io.github.shurshick.fourpdaplus.data.PostMode
import io.github.shurshick.fourpdaplus.data.postTarget
import io.github.shurshick.fourpdaplus.data.forumHome
import io.github.shurshick.fourpdaplus.data.Page
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.Site
import io.github.shurshick.fourpdaplus.data.Attachment
import io.github.shurshick.fourpdaplus.data.attachmentLink
import io.github.shurshick.fourpdaplus.data.topicId
import io.github.shurshick.fourpdaplus.data.reputationPage
import io.github.shurshick.fourpdaplus.data.qmsPage
import org.jsoup.nodes.Entities

@Composable
internal fun PageScreen(
    viewModel: PageViewModel,
    key: PageKey,
    navigate: (PageKey) -> Unit,
    openExternal: (String) -> Unit,
    openAttachments: (String) -> Unit,
    openFile: (Attachment) -> Unit,
    resume: (PageKey) -> Unit,
    share: (PageKey) -> Unit,
    favorite: (String) -> Unit,
    search: (String?, String?) -> Unit,
    searchAuthor: (String, Boolean) -> Unit,
    compose: (ComposerTarget) -> Unit,
    markRead: ((String, () -> Unit) -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var newQms by rememberSaveable { mutableStateOf(false) }
    if (newQms) {
        NewQmsDialog(state.qmsSending, state.qmsError, viewModel::createQms) {
            newQms = false
            viewModel.qmsDialogHandled()
        }
    }
    LaunchedEffect(state.newQmsPage) {
        state.newQmsPage?.let {
            newQms = false
            viewModel.qmsDialogHandled()
            navigate(it)
        }
    }
    val browser = { openExternal(key.url) }
    var filters by remember { mutableStateOf(false) }
    var confirmRead by remember { mutableStateOf(false) }
    var topicMenu by remember { mutableStateOf(false) }
    var readers by remember { mutableStateOf<List<Entry>?>(null) }
    var pageFiles by remember { mutableStateOf<List<Attachment>?>(null) }
    var showFind by remember { mutableStateOf(false) }
    var findText by remember { mutableStateOf("") }
    var reader: WebView? by remember { mutableStateOf(null) }
    val url = Site.link(key.url, key.url)
    val forumId = url?.queryParameter("showforum")
    val profileId = url?.queryParameter("showuser")?.takeIf { key.kind == PageKind.Profile }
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
                    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = viewModel::refresh, enabled = !state.loading) {
                            Text(if (state.loading) "Обновляем…" else "Обновить")
                        }
                        if (key.kind == PageKind.Qms) url?.queryParameter("mid")?.let { member ->
                            TextButton(onClick = { navigate(Site.profile(member)) }) { Text("Профиль") }
                            if (content.qmsRecipient != null) TextButton(onClick = { newQms = true }) { Text("Новый диалог") }
                        }
                        if (forumId != null) {
                            TextButton(onClick = { filters = true }) { Text("Фильтры") }
                            if (markRead != null) TextButton(onClick = { confirmRead = true }) { Text("Прочитано") }
                            TextButton(onClick = { search(forumId, null) }) { Text("Поиск") }
                            if (forumId.toLongOrNull() != null) TextButton(onClick = {
                                compose(ComposerTarget(PostMode.NewTopic, forumId, null, null))
                            }) { Text("Новая тема") }
                        }
                    }
                }
                if (content.entries.isEmpty()) content.emptyMessage?.let { message ->
                    item { Text(message, Modifier.padding(20.dp)) }
                }
                val unreadFirst = url?.queryParameter("fp_unread") == "1"
                val entries = if (unreadFirst) content.entries.sortedByDescending { it.unread } else content.entries
                items(entries, key = { it.key.url }) { entry ->
                    if (entry.key.kind != PageKind.Topic || key.kind == PageKind.Mentions) EntryRow(entry) { navigate(entry.key) }
                    else {
                        var menu by remember { mutableStateOf(false) }
                        EntryRow(entry, actions = {
                            TopicOverflow(entry.unread, menu, { menu = it }) {
                                DropdownMenuItem(text = { Text("Первое сообщение") }, onClick = { menu = false; navigate(entry.key) })
                                entry.firstUnread?.let {
                                    DropdownMenuItem(text = { Text("Новое сообщение") }, onClick = { menu = false; navigate(it) })
                                }
                                entry.lastPost?.let {
                                    DropdownMenuItem(text = { Text("Последнее сообщение") }, onClick = { menu = false; navigate(it) })
                                }
                                DropdownMenuItem(text = { Text("Продолжить чтение") }, onClick = { menu = false; resume(entry.key) })
                                DropdownMenuItem(text = { Text("Поделиться ссылкой") }, onClick = { menu = false; share(entry.key) })
                                topicId(entry.key.url)?.let { topic ->
                                    DropdownMenuItem(text = { Text("Избранное") }, onClick = { menu = false; favorite(topic) })
                                    DropdownMenuItem(text = { Text("Вложения") }, onClick = { menu = false; openAttachments(topic) })
                                }
                            }
                        }) { navigate(entry.firstUnread ?: entry.key) }
                    }
                }
                content.pager?.let { pager -> item { PageNavigation(pager, navigate) } }
                if (content.pager == null) content.next?.let { next ->
                    item {
                        TextButton(onClick = { navigate(next) }, Modifier.padding(12.dp)) { Text("Следующая страница") }
                    }
                }
            }
            is Page.Reputation -> ReputationList(content, key, navigate, viewModel::refresh, state.loading)
            is Page.QmsChat -> Column(Modifier.weight(1f).fillMaxWidth().imePadding()) {
                FlowRow(Modifier.padding(horizontal = 12.dp)) {
                    url?.queryParameter("mid")?.let { member ->
                        TextButton(onClick = { navigate(Site.profile(member)) }) { Text("Профиль") }
                    }
                    TextButton(onClick = viewModel::refresh, enabled = !state.loading && !state.qmsSending) { Text("Обновить") }
                }
                Reader(content.reader, key, { href ->
                    val target = Site.link(key.url, href)?.let(Site::destination)
                    if (target == null) openExternal(href) else navigate(target)
                }, Modifier.weight(1f).fillMaxWidth(), {})
                if (content.canReply) {
                    state.qmsError?.let {
                        Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedTextField(state.qmsDraft, viewModel::qmsText,
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp), enabled = !state.qmsSending,
                        label = { Text("Сообщение QMS") }, minLines = 1, maxLines = 4)
                    TextButton(onClick = viewModel::sendQms, enabled = !state.loading && !state.qmsSending && state.qmsDraft.isNotBlank(),
                        modifier = Modifier.align(Alignment.End).padding(end = 12.dp)) {
                        Text(if (state.qmsSending) "Отправляем…" else "Отправить")
                    }
                }
            }
            is Page.Reader -> {
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (profileId != null) {
                        TextButton(onClick = { navigate(reputationPage(profileId)) }) { Text("Репутация") }
                        TextButton(onClick = { searchAuthor(content.title, true) }) { Text("Сообщения") }
                        TextButton(onClick = { searchAuthor(content.title, false) }) { Text("Темы") }
                        TextButton(onClick = { navigate(qmsPage(profileId)) }) { Text("QMS") }
                    }
                    topicId(key.url)?.let { id ->
                        val parent = content.forum?.let { Site.link(it.url, it.url)?.queryParameter("showforum") }
                        if (parent != null) TextButton(onClick = {
                            compose(ComposerTarget(PostMode.Reply, parent, id, null))
                        }) { Text("Ответить") }
                        TextButton(onClick = { openAttachments(id) }) { Text("Вложения") }
                    }
                    Box {
                        TextButton(onClick = { topicMenu = true }) { Text("Ещё") }
                        DropdownMenu(topicMenu, onDismissRequest = { topicMenu = false }) {
                            DropdownMenuItem(text = { Text("Обновить") }, enabled = !state.loading,
                                onClick = { topicMenu = false; viewModel.refresh() })
                            topicId(key.url)?.let { id ->
                                DropdownMenuItem(text = { Text("Избранное") }, onClick = { topicMenu = false; favorite(id) })
                                DropdownMenuItem(text = { Text("Поиск по теме") }, onClick = { topicMenu = false; search(null, id) })
                                DropdownMenuItem(text = { Text("Кто писал") }, onClick = {
                                    topicMenu = false
                                    val url = forumHome.newBuilder().addQueryParameter("act", "Stats")
                                        .addQueryParameter("CODE", "who").addQueryParameter("t", id).build()
                                    navigate(PageKey(PageKind.Writers, url.toString()))
                                })
                                DropdownMenuItem(text = { Text("Кто читает") }, onClick = { topicMenu = false; readers = content.readers })
                            }
                            content.forum?.let { forum ->
                                DropdownMenuItem(text = { Text("Открыть раздел") }, onClick = { topicMenu = false; navigate(forum) })
                            }
                            if (content.pageFiles.isNotEmpty()) DropdownMenuItem(text = { Text("Файлы страницы") }, onClick = {
                                topicMenu = false
                                pageFiles = content.pageFiles.mapNotNull { attachmentLink(key.url, it, "") }
                            })
                            DropdownMenuItem(text = { Text("Найти на странице") }, onClick = {
                                topicMenu = false
                                showFind = !showFind
                                if (!showFind) { findText = ""; reader?.clearMatches() }
                            })
                            DropdownMenuItem(text = { Text("Поделиться ссылкой") }, onClick = { topicMenu = false; share(key) })
                            DropdownMenuItem(text = { Text("В браузере") }, onClick = { topicMenu = false; browser() })
                        }
                    }
                }
                if (showFind) FlowRow(Modifier.padding(horizontal = 12.dp)) {
                    OutlinedTextField(findText, { text ->
                        findText = text
                        if (text.isBlank()) reader?.clearMatches() else reader?.findAllAsync(text)
                    }, label = { Text("Найти на странице") }, singleLine = true)
                    TextButton(onClick = { reader?.findNext(false) }) { Text("Предыдущий") }
                    TextButton(onClick = { reader?.findNext(true) }) { Text("Следующий") }
                }
                Reader(
                    content, key,
                    { link ->
                        val command = Site.link(key.url, link)?.fragment
                        val post = command?.substringAfterLast('-')?.takeIf { it.toLongOrNull() != null }
                        val parent = content.forum?.let { Site.link(it.url, it.url)?.queryParameter("showforum") }
                        val topic = topicId(key.url)
                        if (post != null && parent != null && topic != null &&
                            (command.startsWith("fp-quote-") || command.startsWith("fp-edit-"))) {
                            compose(ComposerTarget(if (command.startsWith("fp-edit-")) PostMode.Edit else PostMode.Quote,
                                parent, topic, post))
                        } else {
                            val file = attachmentLink(key.url, link, "")
                            val destination = Site.link(key.url, link)?.let(Site::destination)
                            when {
                                file != null -> openFile(file)
                                destination != null -> navigate(destination)
                                else -> openExternal(link)
                            }
                        }
                    },
                    Modifier.weight(1f).fillMaxWidth(),
                    onReady = { reader = it },
                )
                if (content.pager != null) PageNavigation(content.pager, navigate)
                else if (content.previous != null || content.next != null) {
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
    if (confirmRead && forumId != null) AlertDialog(
        onDismissRequest = { confirmRead = false },
        title = { Text("Отметить раздел прочитанным?") },
        confirmButton = {
            TextButton(onClick = { confirmRead = false; markRead?.invoke(forumId, viewModel::refresh) }) { Text("Отметить") }
        },
        dismissButton = { TextButton(onClick = { confirmRead = false }) { Text("Отмена") } },
    )
    if (filters && forumId != null) {
        val url = requireNotNull(Site.link(key.url, key.url))
        val options = ListingOptions(
            order = TopicOrder.entries.firstOrNull { it.wire == url.queryParameter("sort_key") } ?: TopicOrder.Latest,
            ascending = url.queryParameter("sort_by") == "A-Z",
            days = url.queryParameter("prune_day")?.toIntOrNull() ?: 100,
            filter = TopicFilter.entries.firstOrNull { it.wire == url.queryParameter("topicfilter") } ?: TopicFilter.All,
            unreadFirst = url.queryParameter("fp_unread") == "1",
        )
        ListingOptionsDialog(options, { filters = false }) {
            filters = false
            val target = it.apply(url).newBuilder().setQueryParameter("fp_unread", if (it.unreadFirst) "1" else null).build()
            navigate(PageKey(PageKind.Forum, target.toString()))
        }
    }
    readers?.let { members ->
        AlertDialog(
            onDismissRequest = { readers = null },
            title = { Text("Кто читает тему") },
            text = {
                if (members.isEmpty()) Text("4PDA не показал читающих пользователей")
                else LazyColumn {
                    items(members, key = { it.key.url }) { member -> TextButton(onClick = { readers = null; navigate(member.key) }) { Text(member.title) } }
                }
            },
            confirmButton = { TextButton(onClick = { readers = null }) { Text("Закрыть") } },
        )
    }
    pageFiles?.let { files ->
        AlertDialog(
            onDismissRequest = { pageFiles = null },
            title = { Text("Файлы на странице") },
            text = {
                LazyColumn {
                    items(files, key = { it.url.toString() }) { file ->
                        TextButton(onClick = { pageFiles = null; openFile(file) }) { Text(file.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pageFiles = null }) { Text("Закрыть") } },
        )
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
internal fun EntryRow(item: Entry, actions: (@Composable () -> Unit)? = null, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val background = if (item.unread) colors.primaryContainer else colors.background
    val foreground = if (item.unread) colors.onPrimaryContainer else colors.onSurface
    Box(
        Modifier.fillMaxWidth().background(background).combinedClickable(role = Role.Button, onClick = open)
            .semantics { if (item.unread) stateDescription = "Есть новые сообщения" },
    ) {
        if (item.unread) {
            Spacer(Modifier.align(Alignment.CenterStart).padding(start = 5.dp)
                .height(28.dp).fillMaxWidth(0.009f).background(colors.primary))
        }
        val compact = item.key.kind in setOf(PageKind.Topic, PageKind.Profile, PageKind.Qms) || actions != null
        val verticalPadding = if (compact) 10.dp else 16.dp
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = if (actions == null) 20.dp else 52.dp,
            top = verticalPadding, bottom = verticalPadding)) {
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
                style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                fontWeight = if (item.unread) FontWeight.Bold else FontWeight.SemiBold,
            )
            if (item.summary.isNotBlank()) Text(item.summary, Modifier.padding(top = if (compact) 2.dp else 5.dp),
                color = foreground, style = MaterialTheme.typography.bodyMedium,
                maxLines = if (compact) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
        }
        if (actions != null) Box(Modifier.align(Alignment.TopEnd).padding(end = 2.dp)) { actions() }
    }
    HorizontalDivider(Modifier.padding(horizontal = 20.dp))
}

@Composable
internal fun TopicOverflow(
    unread: Boolean,
    expanded: Boolean,
    setExpanded: (Boolean) -> Unit,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    IconButton(onClick = { setExpanded(true) }, enabled = enabled) {
        Icon(painterResource(R.drawable.ic_more_vert), "Меню темы",
            tint = if (unread) colors.onPrimaryContainer else colors.onSurfaceVariant)
    }
    DropdownMenu(expanded, onDismissRequest = { setExpanded(false) }, content = content)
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun Reader(page: Page.Reader, key: PageKey, onLink: (String) -> Unit, modifier: Modifier, onReady: (WebView?) -> Unit) {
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
        header { font-weight: bold; opacity: .9 } details { margin: 8px 0; padding: 8px; border: 1px solid; border-radius: 6px }
        summary { cursor: pointer } blockquote { margin-left: 0; border-left: 3px solid ${link.css()}; padding-left: 12px }
        </style></head><body><h1>${Entities.escape(page.title)}</h1>${page.html}</body></html>
    """.trimIndent()
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                // The view renders sanitized HTML with a CSP that blocks scripts. The app only runs the fixed anchor scroll.
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
        },
        modifier = modifier,
        onRelease = { onReady(null); it.destroy() },
        update = { view ->
            view.setBackgroundColor(background)
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    val post = page.target ?: postTarget(key.url)
                    if (post != null && post.all(Char::isDigit)) {
                        view.evaluateJavascript("document.getElementById('entry$post')?.scrollIntoView()", null)
                    }
                    onReady(view)
                }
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

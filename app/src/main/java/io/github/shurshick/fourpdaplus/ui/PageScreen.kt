package io.github.shurshick.fourpdaplus.ui

import android.content.ActivityNotFoundException
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import io.github.shurshick.fourpdaplus.data.matchesFilter
import io.github.shurshick.fourpdaplus.data.removableItems
import io.github.shurshick.fourpdaplus.data.QmsRemoval
import androidx.compose.runtime.Composable
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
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
import io.github.shurshick.fourpdaplus.data.VoteResult
import io.github.shurshick.fourpdaplus.data.POST_MENU_PARAMETER
import io.github.shurshick.fourpdaplus.data.POST_QUOTE_PARAMETER
import io.github.shurshick.fourpdaplus.data.forumHome
import io.github.shurshick.fourpdaplus.data.Page
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.Site
import io.github.shurshick.fourpdaplus.data.Attachment
import io.github.shurshick.fourpdaplus.data.attachmentLink
import io.github.shurshick.fourpdaplus.data.topicId
import io.github.shurshick.fourpdaplus.data.LocalNote
import io.github.shurshick.fourpdaplus.data.topicNote
import io.github.shurshick.fourpdaplus.data.reputationPage
import io.github.shurshick.fourpdaplus.data.qmsPage
import io.github.shurshick.fourpdaplus.data.qmsThreadUrl
import io.github.shurshick.fourpdaplus.data.canExportReader
import kotlinx.coroutines.flow.drop

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PageScreen(
    viewModel: PageViewModel,
    key: PageKey,
    navigate: (PageKey) -> Unit,
    openExternal: (String) -> Unit,
    back: () -> Unit,
    openAttachments: (String) -> Unit,
    openFile: (Attachment) -> Unit,
    resume: (PageKey) -> Unit,
    share: (PageKey) -> Unit,
    favorite: (String) -> Unit,
    notes: (String, String) -> Unit,
    addNote: (LocalNote) -> Unit,
    search: (String?, String?) -> Unit,
    searchAuthor: (String, String, Boolean) -> Unit,
    compose: (ComposerTarget) -> Unit,
    quickReply: ((String, String) -> Unit)?,
    home: (@Composable () -> Unit)? = null,
    owner: String,
    markRead: ((String, () -> Unit) -> Unit)? = null,
) {
    var filterText by rememberSaveable(key, owner) { mutableStateOf("") }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tabs = LocalTabs.current
    val pageTitle = when (val visible = state.value) {
        is Page.Reader -> visible.title
        is Page.Listing -> visible.title
        else -> null
    }
    LaunchedEffect(pageTitle) {
        if (!pageTitle.isNullOrBlank() && key != Site.allNews && key.kind != PageKind.Qms) tabs.label(pageTitle)
    }
    viewModel.newDialog?.let { draft ->
        NewQmsDialog(viewModel, draft, state, (state.value as? Page.Listing)?.qmsRecipient.orEmpty(), state.qmsSending, state.qmsError, viewModel::createQms) {
            viewModel.qmsDialogHandled()
        }
    }
    LaunchedEffect(state.newQmsPage) {
        state.newQmsPage?.let {
            viewModel.qmsDialogHandled()
            navigate(it)
        }
    }
    val browser = { openExternal(key.url) }
    state.editor?.let { CommunityDialog(it, viewModel) }
    var filters by remember { mutableStateOf(false) }
    var confirmRead by remember { mutableStateOf(false) }
    var topicMenu by remember { mutableStateOf(false) }
    var vote by remember(viewModel) { mutableStateOf<Pair<String, Boolean>?>(null) }
    var postMenu by rememberSaveable(key.url) { mutableStateOf<String?>(null) }
    var readers by remember { mutableStateOf<List<Entry>?>(null) }
    var pageFiles by remember { mutableStateOf<List<Attachment>?>(null) }
    var showFind by remember { mutableStateOf(false) }
    val query = remember { TextFieldState() }
    var reader: WebView? by remember { mutableStateOf(null) }
    val url = Site.link(key.url, key.url)
    val contacts = LocalContacts.current
    if (key.kind == PageKind.Qms && url?.queryParameter("mid") == null) {
        val listing = state.value as? Page.Listing
        LaunchedEffect(listing, owner) {
            if (listing != null) contacts.value = listing.entries
        }
    }
    val forumId = url?.queryParameter("showforum")
    val profileId = url?.queryParameter("showuser")?.takeIf { key.kind == PageKind.Profile }
    val topic = topicId(key.url).takeIf { key.kind == PageKind.Topic }
    var moderator by remember(key) { mutableStateOf(false) }
    if (moderator && topic != null && owner != "guest") {
        ModerationDialog(topic, viewModel) { moderator = false }
    }
    val chatRoute = key.kind == PageKind.Qms && qmsThreadUrl(key.url)
    val page = state.value as? Page.Reader
    val chat = state.value as? Page.QmsChat
    val context = LocalContext.current
    var jumpToComments by remember(key) { mutableStateOf(false) }
    LaunchedEffect(state.changed) {
        val message = when (state.changed) {
            CommunityKind.Comment -> { jumpToComments = true; "Комментарий опубликован" }
            CommunityKind.Profile -> "Профиль сохранён"
            CommunityKind.Like -> "Оценка учтена"
            null -> return@LaunchedEffect
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        viewModel.changeShown()
    }
    val saveDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        viewModel.savePage(context.contentResolver, uri) { name ->
            if (uri != null) indexOffline(context.applicationContext, owner, uri, name)
        }
    }
    fun savePage(content: Page.Reader) {
        val name = viewModel.preparePageExport(content) ?: return
        try {
            saveDocument.launch(name)
        } catch (_: ActivityNotFoundException) {
            viewModel.savePage(context.contentResolver, null)
            Toast.makeText(context, "Выбор файла недоступен", Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(state.pageSaved) {
        val saved = state.pageSaved ?: return@LaunchedEffect
        val message = if (saved) "Страница сохранена" else "Не удалось сохранить страницу"
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        viewModel.pageSaveMessageShown()
    }
    var matches by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var renderedHtml by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(jumpToComments, renderedHtml, page?.html, reader) {
        val view = reader ?: return@LaunchedEffect
        if (jumpToComments && renderedHtml != null && renderedHtml == page?.html) {
            view.evaluateJavascript("document.getElementById('comments')?.scrollIntoView()", null)
            jumpToComments = false
        }
    }
    val onReaderReady: (WebView?) -> Unit = { view ->
        reader = view
        renderedHtml = if (view == null) null else page?.html
        if (showFind && query.text.isNotBlank()) view?.findAllAsync(query.text.toString())
    }
    fun closeFind() {
        showFind = false
        query.clearText()
        reader?.clearMatches()
    }
    BackHandler(enabled = showFind) { closeFind() }
    LaunchedEffect(reader, showFind) {
        matches = null
        val web = reader ?: return@LaunchedEffect
        if (!showFind) return@LaunchedEffect
        web.setFindListener { index, total, done ->
            if (done && query.text.isNotBlank()) matches = (if (total == 0) 0 else index + 1) to total
        }
        try {
            snapshotFlow { query.text.toString() }.collect { text ->
                matches = null
                if (text.isBlank()) web.clearMatches() else web.findAllAsync(text)
            }
        } finally {
            web.setFindListener(null)
        }
    }
    var removing by remember(viewModel) { mutableStateOf(false) }
    var selectedRemoval by remember(viewModel) { mutableStateOf<QmsRemoval?>(null) }
    if (removing) {
        val selected = selectedRemoval
        val candidates = remember(state.value) { state.value?.removableItems().orEmpty().asReversed() }
        val close = { removing = false; selectedRemoval = null }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(when {
                selected == null -> if (chatRoute) "Выберите сообщение" else "Выберите диалог"
                selected.thread -> "Удалить весь диалог?"
                else -> "Удалить сообщение?"
            }) },
            text = {
                if (selected == null) LazyColumn {
                    items(candidates) { candidate ->
                        TextButton(onClick = { selectedRemoval = candidate }) {
                            Text(candidate.label, Modifier.fillMaxWidth(), maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else Column {
                    Text(selected.label, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Text("Отменить удаление на 4PDA нельзя.", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                if (selected != null) TextButton(enabled = selected in candidates && !state.loading && !state.qmsSending, onClick = {
                    close()
                    viewModel.removeQms(selected)
                }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = close) { Text("Отмена") } },
        )
    }
    LaunchedEffect(state.removalResult) {
        state.removalResult?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.removalShown()
        }
    }
    var confirmReply by remember(key) { mutableStateOf(false) }
    if (confirmReply && chat != null) AlertDialog(
        onDismissRequest = { confirmReply = false },
        title = { Text("Отправить ответ в QMS?") },
        text = { Text(chat.reader.title + if (state.media.isEmpty()) "" else " · Файлов: " + state.media.size) },
        confirmButton = { TextButton(enabled = !state.qmsSending && !state.loading, onClick = {
            confirmReply = false
            viewModel.sendQms()
        }) { Text("Отправить") } },
        dismissButton = { TextButton(onClick = { confirmReply = false }) { Text("Отмена") } },
    )
    var intervalDialog by remember { mutableStateOf(false) }
    if (intervalDialog) ChatIntervalDialog { intervalDialog = false }
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = androidx.activity.compose.LocalActivity.current as? io.github.shurshick.fourpdaplus.MainActivity
    if (activity != null && LocalReading.current.fullscreen && key.kind in setOf(PageKind.Topic, PageKind.Article, PageKind.Device)) {
        androidx.lifecycle.compose.LifecycleResumeEffect(key1 = activity) {
            val bars = androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            val behavior = bars.systemBarsBehavior
            bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            onPauseOrDispose {
                bars.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                bars.systemBarsBehavior = behavior
            }
        }
    }
    if (activity != null && reader != null && !showFind && LocalReading.current.volumeScroll &&
        key.kind in setOf(PageKind.Topic, PageKind.Article, PageKind.Device)) {
        androidx.lifecycle.compose.LifecycleResumeEffect(reader) {
            val current = reader
            activity.volumeReader = current
            onPauseOrDispose {
                if (activity.volumeReader === current) activity.volumeReader = null
            }
        }
    }
    val interval = LocalReading.current.chatInterval
    if (chat != null && interval > 0) LaunchedEffect(lifecycleOwner, viewModel, interval) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(interval * 1000L)
                viewModel.pollChat()
            }
        }
    }
    LaunchedEffect(viewModel, chatRoute) {
        if (chatRoute) snapshotFlow { viewModel.qmsDraft.text.toString() }.drop(1).collect { viewModel.clearQmsError() }
    }
    Column(Modifier.fillMaxSize().then(if (chatRoute || showFind) Modifier.imePadding() else Modifier)) {
        if (key.kind in setOf(PageKind.Article, PageKind.Device, PageKind.Rules) && page == null) {
            ReaderBar(when (key.kind) {
                PageKind.Device -> "Устройство"
                PageKind.Rules -> "Правила форума"
                else -> "Статья"
            }, back) {}
        }
        val parent = page?.forum?.let { Site.link(it.url, it.url)?.queryParameter("showforum") }
        val reply: (() -> Unit)? = if (topic != null && parent != null) ({
            if (quickReply != null) quickReply(parent, topic)
            else compose(ComposerTarget(PostMode.Reply, parent, topic, null))
        }) else null
        val replyLabel = if (quickReply != null) "Быстрый ответ" else "Ответить"
        val chatMember = if (chatRoute) url?.queryParameter("mid") else null
        val partner = chatMember?.let { member ->
            remember(contacts.value, member) {
                contacts.value.firstOrNull { Site.link(it.key.url, it.key.url)?.queryParameter("mid") == member }
            }
        }
        if (topic != null || chatRoute) {
            val position = page?.pager?.let { pager ->
                pager.count?.let { "Стр. ${pager.page} / $it" } ?: "Стр. ${pager.page}"
            } ?: page?.pageNumber?.takeIf(String::isNotBlank)?.let { "Стр. $it" }
            ReaderBar(page?.title ?: partner?.title ?: if (chatRoute) "QMS" else "Тема", back,
                if (partner != null) "QMS" else position, contact = partner) {
                if (topic != null && page != null || chat != null) IconButton(onClick = {
                    if (showFind) closeFind() else showFind = true
                }) { Icon(painterResource(R.drawable.ic_search), "Найти на странице") }
                TabButton()
                Box {
                    var group by remember(topicMenu) { mutableStateOf("") }
                    TopicOverflow(false, topicMenu, { topicMenu = it }, description = if (chatRoute) "Меню диалога" else "Меню темы") {
                        if (topic != null) {
                            if (group.isEmpty()) MenuAction("Вложения темы", { topicMenu = false }) { openAttachments(topic) }
                            if (group.isNotEmpty()) MenuAction("‹  Меню темы", {}, { group = "" })
                            if (page != null && group.isEmpty()) {
                                if (parent != null) MenuAction("Ответить", { topicMenu = false }) {
                                    compose(ComposerTarget(PostMode.Reply, parent, topic, null))
                                }
                                MenuAction("Избранное", { topicMenu = false }) { favorite(topic) }
                                MenuAction("Перейти  ›", {}) { group = "go" }
                                MenuAction("Участники  ›", {}) { group = "people" }
                                MenuAction("Заметки темы  ›", {}) { group = "notes" }
                                MenuAction("Поиск по теме", { topicMenu = false }) { search(null, topic) }
                                ExportPageItem(state.savingPage) { topicMenu = false; savePage(page) }
                            }
                            if (page != null && group == "notes") {
                                MenuAction("Добавить заметку", { topicMenu = false }) { addNote(topicNote(topic, page.title)) }
                                MenuAction("Заметки темы", { topicMenu = false }) { notes(topic, page.title) }
                            }
                            if (page != null && group == "people") {
                                if (owner != "guest") MenuAction("Куратор темы", { topicMenu = false }) { moderator = true }
                                MenuAction("Кто писал", { topicMenu = false }) {
                                    val writersUrl = forumHome.newBuilder().addQueryParameter("act", "Stats")
                                        .addQueryParameter("CODE", "who").addQueryParameter("t", topic).build()
                                    navigate(PageKey(PageKind.Writers, writersUrl.toString()))
                                }
                                MenuAction("Кто читает", { topicMenu = false }) { readers = page.readers }
                            }
                            if (page != null && group == "go") {
                                MenuAction("Шапка", { topicMenu = false }) {
                                    val first = page.pager?.first
                                    if (first != null && page.pager.page != 1) navigate(first) else {
                                        reader?.evaluateJavascript("document.querySelector('.forum-post > details')?.setAttribute('open','')", null)
                                        reader?.pageUp(true)
                                    }
                                }
                                MenuAction("Тема", { topicMenu = false }) {
                                    reader?.evaluateJavascript("document.querySelector('.forum-post > details')?.removeAttribute('open')", null)
                                    reader?.pageUp(true)
                                }
                                MenuAction("В начало страницы", { topicMenu = false }) { reader?.pageUp(true) }
                                MenuAction("В конец страницы", { topicMenu = false }) { reader?.pageDown(true) }
                                page.forum?.let { forum ->
                                    MenuAction("Открыть раздел", { topicMenu = false }) { navigate(forum) }
                                }
                                if (page.pageFiles.isNotEmpty()) MenuAction("Файлы страницы", { topicMenu = false }) {
                                    pageFiles = page.pageFiles.mapNotNull { attachmentLink(key.url, it, "") }
                                }
                            }
                            if (group.isEmpty()) {
                                MenuAction("Поделиться ссылкой", { topicMenu = false }) { share(key) }
                                MenuAction("В браузере", { topicMenu = false }, browser)
                            }
                        } else {
                            url?.queryParameter("mid")?.let { member ->
                                MenuAction("Профиль собеседника", { topicMenu = false }) { navigate(Site.profile(member)) }
                            }
                            if (chat != null && chat.messages.any { it.id.isNotBlank() }) {
                                MenuAction("Удалить сообщение…", { topicMenu = false }) { removing = true }
                            }
                            MenuAction("Обновление QMS", { topicMenu = false }) { intervalDialog = true }
                            if (chat != null && chat.reader.pageFiles.isNotEmpty()) MenuAction("Вложения диалога", { topicMenu = false }) {
                                pageFiles = chat.reader.pageFiles.mapNotNull { attachmentLink(key.url, it, "") }
                            }
                            if (chat != null) MenuAction("К последним сообщениям", { topicMenu = false }) { reader?.pageDown(true) }
                        }
                        if (chat != null) MenuAction("Найти на странице", { topicMenu = false }) {
                            if (showFind) closeFind() else showFind = true
                        }
                    }
                }
            }
        }
        if (topic != null && page?.pager != null && !showFind) {
            androidx.compose.material3.HorizontalDivider()
            PageNavigation(page.pager, navigate, showEnds = true)
            androidx.compose.material3.HorizontalDivider()
        }
        var showContacts by rememberSaveable(key.url) { mutableStateOf(false) }
        if (chatMember != null && chat != null && !showFind) {
            androidx.compose.material3.HorizontalDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable { navigate(qmsPage(chatMember)) }.padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(painterResource(R.drawable.ic_chat), null, Modifier.size(20.dp))
                Text(chat.reader.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall)
                if (contacts.value.isNotEmpty()) IconButton(onClick = { showContacts = !showContacts }) {
                    Icon(painterResource(R.drawable.ic_chevron_right), "Собеседники",
                        Modifier.rotate(if (showContacts) -90f else 90f))
                }
            }
            androidx.compose.material3.HorizontalDivider()
        }
        if (chatRoute && showContacts && !showFind && contacts.value.isNotEmpty()) {
            val member = url?.queryParameter("mid")
            val recent = remember(contacts.value, member) {
                contacts.value.sortedByDescending { Site.link(it.key.url, it.key.url)?.queryParameter("mid") == member }.take(8)
            }
            LazyRow(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background), contentPadding = PaddingValues(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(recent, key = { it.key.url }) { contact ->
                    HeaderChip(contact.title, R.drawable.ic_chat,
                        Site.link(contact.key.url, contact.key.url)?.queryParameter("mid") == member) { navigate(contact.key) }
                }
            }
        }
        if (showFind) ReaderFindBar(query, matches, { reader?.findNext(it) }, ::closeFind)
        if (state.loading && state.value == null || state.savingPage) LinearProgressIndicator(Modifier.fillMaxWidth())
        val failure = state.failure
        if (failure != null && state.localResults) {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
                .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(if (failure.reason == FailureReason.Challenge) "4PDA требует проверки в браузере" else "Поиск на сайте недоступен",
                    style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = browser) { Text("Искать в браузере") }
                    IconButton(onClick = viewModel::refresh) { Icon(painterResource(R.drawable.ic_refresh), "Повторить") }
                }
            }
        } else if (failure != null) Failure(failure, state.fromCache, viewModel::refresh, browser)
        val body: @Composable ColumnScope.() -> Unit = {
            when (val content = state.value) {
                is Page.Listing -> if (key.kind == PageKind.Devices) {
                    DeviceList(content, navigate)
                } else LazyColumn(Modifier.fillMaxSize()) {
                    if (key.kind == PageKind.Feed && !state.localResults) item {
                        NewsShortcuts(if (home != null) ({ navigate(Site.allNews) }) else null, navigate, filterText) { filterText = it }
                    }
                    if (key.kind != PageKind.Mentions) item {
                        if (key.kind == PageKind.Qms) {
                            val member = url?.queryParameter("mid")
                            if (member != null) {
                                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Row(Modifier.weight(1f).heightIn(min = 52.dp).clickable { navigate(Site.profile(member)) },
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Initial(content.title)
                                        Text(content.title, Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.titleMedium,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (content.qmsRecipient != null) androidx.compose.material3.FilledIconButton(onClick = viewModel::openDialog) {
                                        Icon(painterResource(R.drawable.ic_compose), "Новый диалог")
                                    }
                                    Box {
                                        TopicOverflow(false, topicMenu, { topicMenu = it }, description = "Меню диалогов") {
                                            MenuAction("Профиль", { topicMenu = false }) { navigate(Site.profile(member)) }
                                            if (content.removableThreads.isNotEmpty() && !state.qmsSending)
                                                MenuAction("Удалить диалог…", { topicMenu = false }) { removing = true }
                                        }
                                    }
                                }
                            }
                            SearchField(if (member == null) "Поиск контактов" else "Поиск диалогов", filterText) { filterText = it }
                        } else if (key != Site.allNews && content.title.isNotBlank()) Title(content.title)
                        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (forumId != null) {
                                IconButton(onClick = { filters = true }) {
                                    Icon(painterResource(R.drawable.ic_filter), "Фильтры")
                                }
                                IconButton(onClick = { search(forumId, null) }) {
                                    Icon(painterResource(R.drawable.ic_search), "Поиск по разделу")
                                }
                                if (markRead != null || forumId.toLongOrNull() != null) Box {
                                    TopicOverflow(false, topicMenu, { topicMenu = it }, description = "Действия с разделом") {
                                        if (forumId.toLongOrNull() != null) MenuAction("Новая тема", { topicMenu = false }) {
                                            compose(ComposerTarget(PostMode.NewTopic, forumId, null, null))
                                        }
                                        if (markRead != null) MenuAction("Отметить прочитанным", { topicMenu = false }) { confirmRead = true }
                                    }
                                }
                            }
                        }
                    }
                    if (content.entries.isEmpty()) content.emptyMessage?.let { message ->
                        item { Text(message, Modifier.padding(20.dp)) }
                    }
                    val unreadFirst = url?.queryParameter("fp_unread") == "1"
                    val filtered = if (filterText.isBlank()) content.entries else content.entries.filter { it.matchesFilter(filterText) }
                    if (filtered.isEmpty() && content.entries.isNotEmpty()) item {
                        Text("На этой странице совпадений нет", Modifier.padding(16.dp))
                    }
                    val entries = if (unreadFirst) filtered.sortedByDescending { it.unread } else filtered
                    var previousDate = ""
                    if (home != null && entries.size <= 3) item(key = "home") { home() }
                    entries.forEachIndexed { index, original ->
                        if (home != null && index == 3) item(key = "home") { home() }
                        val entry = if (key.kind == PageKind.Feed && original.metadata == previousDate) {
                            original.copy(metadata = "")
                        } else original
                        previousDate = original.metadata
                        item(key = entry.key.url) {
                            if (entry.key.kind != PageKind.Topic || key.kind == PageKind.Mentions) EntryRow(entry, featured = home != null && index == 0) { navigate(entry.key) }
                            else {
                                var menu by remember { mutableStateOf(false) }
                                EntryRow(entry, actions = {
                                    TopicOverflow(entry.unread, menu, { menu = it }) {
                                        MenuAction("В новой вкладке", { menu = false }) { tabs.open(entry.key) }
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
                                            DropdownMenuItem(text = { Text("Заметки темы") }, onClick = { menu = false; notes(topic, entry.title) })
                                            DropdownMenuItem(text = { Text("Вложения") }, onClick = { menu = false; openAttachments(topic) })
                                        }
                                    }
                                }) { navigate(entry.firstUnread ?: entry.key) }
                            }
                        }
                    }
                    content.pager?.let { pager -> item { PageNavigation(pager, navigate) } }
                    if (content.pager == null) content.next?.let { next ->
                        item {
                            TextButton(onClick = { navigate(next) }, Modifier.padding(12.dp)) { Text("Следующая страница") }
                        }
                    }
                }
                is Page.Profile -> if (profileId != null) ProfileScreen(
                    content.value,
                    edit = if (owner == profileId && content.value.canEdit) ({
                        viewModel.openCommunity(CommunityEditor(CommunityKind.Profile))
                    }) else null,
                    onQms = { navigate(qmsPage(profileId)) },
                    onReputation = { navigate(reputationPage(profileId)) },
                    onPosts = { searchAuthor(profileId, content.value.name, true) },
                    onTopics = { searchAuthor(profileId, content.value.name, false) },
                    onLink = { link ->
                        val destination = Site.link(key.url, link)?.let(Site::destination)
                        if (destination == null) openExternal(link) else navigate(destination)
                    },
                    browser = browser, share = { share(key) },
                )
                is Page.Reputation -> ReputationList(content, key, navigate)
                is Page.QmsChat -> {
                    Reader(
                        content.reader, key, { href ->
                            val target = Site.link(key.url, href)?.let(Site::destination)
                            if (target == null) openExternal(href) else navigate(target)
                        }, Modifier.weight(1f).fillMaxWidth(), showTitle = false, followLatest = state.qmsSent,
                        refreshing = state.manualRefresh, onRefresh = if (state.qmsSending) null else viewModel::refresh,
                        onReady = onReaderReady,
                    )
                    if (content.canReply) {
                        val confirm = LocalReading.current.confirmChat
                        QmsComposer(viewModel, state, viewModel.qmsDraft, state.qmsSending, state.loading, state.qmsError) {
                            if (confirm || state.media.isNotEmpty()) confirmReply = true else viewModel.sendQms()
                        }
                    }
                }
                is Page.Reader -> {
                    if (topic == null) ReaderBar(if (key.kind == PageKind.Article) "Статья" else content.title, back) {
                        if (content.canComment) IconButton(onClick = {
                            viewModel.openCommunity(CommunityEditor(CommunityKind.Comment))
                        }) { Icon(painterResource(R.drawable.ic_compose), "Написать комментарий") }
                        if (content.comments > 0 && LocalReading.current.comments) TextButton(onClick = {
                            jumpToComments = true
                        }) {
                            Icon(painterResource(R.drawable.ic_chat), "Комментарии", Modifier.size(18.dp))
                            Text(content.comments.toString(), Modifier.padding(start = 4.dp))
                        }
                        TabButton()
                        Box {
                            TopicOverflow(false, topicMenu, { topicMenu = it }, description = "Меню страницы") {
                                if (content.canComment) MenuAction("Комментировать", { topicMenu = false }) {
                                    viewModel.openCommunity(CommunityEditor(CommunityKind.Comment))
                                }
                                if (content.canLike) MenuAction("Нравится · ${content.articleLikes}", { topicMenu = false }) {
                                    viewModel.openCommunity(CommunityEditor(CommunityKind.Like, confirm = true))
                                }
                                MenuAction("Найти на странице", { topicMenu = false }) {
                                    if (showFind) closeFind() else showFind = true
                                }
                                if (key.kind.canExportReader) ExportPageItem(state.savingPage) {
                                    topicMenu = false
                                    savePage(content)
                                }
                                MenuAction("Поделиться ссылкой", { topicMenu = false }) { share(key) }
                                MenuAction("В браузере", { topicMenu = false }, browser)
                            }
                        }
                    }
                    Reader(
                        content, key,
                        { link ->
                            val action = Site.link(key.url, link)?.takeIf { it.queryParameter("showtopic") == topic }
                            val post = action?.queryParameter(POST_MENU_PARAMETER)?.takeIf { (it.toLongOrNull() ?: 0) > 0 }
                            val quote = action?.queryParameter(POST_QUOTE_PARAMETER)?.takeIf { (it.toLongOrNull() ?: 0) > 0 }
                            val parent = content.forum?.let { Site.link(it.url, it.url)?.queryParameter("showforum") }
                            val author = content.authors[action?.queryParameter("fp_nick")]
                            val up = action?.queryParameter("fp_up")
                            val rated = up ?: action?.queryParameter("fp_down")
                            val replyId = action?.queryParameter("fp_reply")
                            val likeId = action?.queryParameter("fp_like")
                            if (key.kind == PageKind.Article && replyId != null && replyId in content.replies) {
                                val name = content.replies.getValue(replyId)
                                viewModel.openCommunity(CommunityEditor(CommunityKind.Comment, replyId, name, text = "$name, "))
                            } else if (key.kind == PageKind.Article && likeId != null && likeId in content.likeTargets) {
                                viewModel.openCommunity(CommunityEditor(CommunityKind.Like, likeId, confirm = true))
                            } else if (topic != null && parent != null && author != null) {
                                compose(ComposerTarget(PostMode.Reply, parent, topic, null, author))
                            } else if (rated != null && rated in content.votable) {
                                if (!state.voting) vote = rated to (up != null)
                            } else if (topic != null && post != null) {
                                postMenu = post
                            } else if (topic != null && quote != null && parent != null) {
                                compose(ComposerTarget(PostMode.Quote, parent, topic, quote))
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
                        showTitle = key.kind == PageKind.Article,
                        topicUrl = state.resolvedUrl.takeIf { topic != null },
                        onVisiblePost = viewModel::rememberPost,
                        quoteSelection = if (topic != null && content.forum != null && owner != "guest") { id, selected ->
                            val forum = Site.link(content.forum.url, content.forum.url)?.queryParameter("showforum")
                            if (forum != null && id in content.authors) {
                                val excerpt = io.github.shurshick.fourpdaplus.data.selectedQuote(id, content.authors.getValue(id), selected)
                                compose(ComposerTarget(PostMode.Reply, forum, topic, null, selectionQuote = excerpt))
                            }
                        } else null,
                        refreshing = state.manualRefresh, onRefresh = viewModel::refresh,
                        onReady = onReaderReady,
                    )
                    if (content.pager != null) {
                        if (topic == null) PageNavigation(content.pager, navigate)
                    }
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
                null -> if (home != null) LazyColumn { item(key = "home") { home() } }
            }
        }
        if (page != null || chat != null) {
            Column(Modifier.weight(1f), content = body)
            if (topic != null && reply != null && !showFind) {
                val colors = MaterialTheme.colorScheme
                androidx.compose.material3.HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { openAttachments(topic) }) {
                        Icon(painterResource(R.drawable.ic_attachment), "Файлы этой темы")
                    }
                    Row(Modifier.weight(1f).clip(MaterialTheme.shapes.extraLarge).background(colors.surfaceContainer)
                        .clickable(role = Role.Button, onClick = reply).semantics { contentDescription = replyLabel }
                        .heightIn(min = 46.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Ответить в тему…", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    androidx.compose.material3.FilledIconButton(onClick = reply) {
                        Icon(painterResource(R.drawable.ic_reply), "Открыть ответ")
                    }
                }
            }
        } else {
            PullToRefreshBox(
                isRefreshing = state.manualRefresh && state.value != null, onRefresh = viewModel::refresh,
                modifier = Modifier.weight(1f).fillMaxWidth().semantics {
                    if (!state.loading && state.value != null) {
                        customActions = listOf(CustomAccessibilityAction("Обновить") { viewModel.refresh(); true })
                    }
                },
            ) { Column(Modifier.fillMaxSize(), content = body) }
        }
    }
    LaunchedEffect(state.voteResult) {
        val message = when (state.voteResult) {
            VoteResult.Accepted -> "Оценка принята"
            VoteResult.AlreadyVoted -> "Ты уже оценил это сообщение"
            VoteResult.Unknown -> "4PDA не подтвердил оценку"
            null -> return@LaunchedEffect
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        viewModel.voteShown()
    }
    vote?.let { (id, positive) ->
        val author = page?.authors?.get(id)
        if (author != null && id in page.votable) {
            val label = if (positive) "Хорошо" else "Плохо"
            AlertDialog(
                onDismissRequest = { vote = null },
                title = { Text("Оценить сообщение?") },
                text = { Text("Автор · $author\n«$label»") },
                confirmButton = { TextButton(onClick = {
                    vote = null
                    viewModel.vote(id, positive)
                }) { Text("Оценить") } },
                dismissButton = { TextButton(onClick = { vote = null }) { Text("Отмена") } },
            )
        }
    }
    var reputation by remember(viewModel) { mutableStateOf<io.github.shurshick.fourpdaplus.data.ReputationAction?>(null) }
    reputation?.let { action ->
        ReputationDialog(viewModel, action, page?.authors?.get(action.post) ?: "Участник №${action.member}") {
            reputation = null
        }
    }
    val post = postMenu
    if (post != null && page != null && topic != null) {
        val parent = page.forum?.let { Site.link(it.url, it.url)?.queryParameter("showforum") }
        LaunchedEffect(viewModel, page, state.loading) {
            if (post !in page.signaturePosts && state.failure == null) viewModel.loadSignatures(page)
        }
        val close = { postMenu = null }
        AlertDialog(
            onDismissRequest = close,
            title = { Text("Сообщение") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (parent != null) MenuAction("Цитата", close) {
                        compose(ComposerTarget(PostMode.Quote, parent, topic, post))
                    }
                    for (action in page.reputationActions.filter { it.post == post }.sortedByDescending { it.increase }) {
                        MenuAction(if (action.increase) "Повысить репутацию" else "Понизить репутацию", close) {
                            reputation = action
                        }
                    }
                    MenuAction("Заметка", close) { addNote(topicNote(topic, page.title, post)) }
                    MenuAction("Ссылка на сообщение", close) { topicNote(topic, page.title, post).postPage()?.let(share) }
                    if (post in page.signaturePosts && renderedHtml == page.html) MenuAction("Подпись автора", close) {
                        reader?.evaluateJavascript(
                            """
                            (() => {
                                const footer = document.getElementById('entry$post')?.querySelector(':scope > footer.post-signature');
                                if (!footer) return;
                                const detail = footer.querySelector('details');
                                detail.ontoggle = () => { if (!detail.open) footer.classList.remove('show-signature'); };
                                footer.classList.add('show-signature');
                                detail.open = true;
                                footer.scrollIntoView({block: 'nearest'});
                            })()
                            """.trimIndent(),
                            null,
                        )
                    }
                    if (parent != null && post in page.editablePosts) MenuAction("Редактировать", close) {
                        compose(ComposerTarget(PostMode.Edit, parent, topic, post))
                    }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text("Закрыть") } },
        )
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
            title = { Text(if (chatRoute) "Вложения диалога" else "Файлы на странице") },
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
        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
internal fun EntryRow(item: Entry, featured: Boolean = false, actions: (@Composable () -> Unit)? = null, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (item.key.kind == PageKind.Qms && actions == null) {
        val thread = qmsThreadUrl(item.key.url)
        Row(Modifier.fillMaxWidth()
            .background(if (item.unread) colors.primaryContainer else colors.surface)
            .clickable(role = Role.Button, onClick = open).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (thread) Icon(painterResource(R.drawable.ic_chat), null, Modifier.size(22.dp),
                tint = if (item.unread) colors.primary else colors.onSurfaceVariant)
            else Box {
                Initial(item.title)
                if (item.image != null && LocalReading.current.images)
                    AsyncImage(item.image, null, Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f).heightIn(min = 32.dp), verticalArrangement = Arrangement.Center) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = if (item.unread) FontWeight.Bold else FontWeight.Medium)
                if (item.metadata.isNotBlank()) Text(item.metadata, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (item.unread) Text(item.unreadCount.toString(), Modifier.background(colors.primary, MaterialTheme.shapes.medium)
                .padding(horizontal = 7.dp, vertical = 2.dp).semantics { stateDescription = item.summary },
                style = MaterialTheme.typography.labelMedium, color = colors.onPrimary)
        }
        androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 68.dp, end = 16.dp))
        return
    }
    val background = if (item.unread) androidx.compose.ui.graphics.lerp(colors.surface, colors.primary, .09f) else colors.surface
    val foreground = colors.onSurface
    Box(
        Modifier.fillMaxWidth().background(background),
    ) {
        if (item.unread) {
            Spacer(Modifier.align(Alignment.TopStart).padding(start = 4.dp, top = 10.dp)
                .height(16.dp).width(4.dp).background(colors.primary, MaterialTheme.shapes.small))
        }
        val news = item.key.kind == PageKind.Article
        val showImage = LocalReading.current.images && (!news || LocalReading.current.feedImages)
        val compact = (news && LocalReading.current.compactNews) || item.key.kind in setOf(PageKind.Topic, PageKind.Profile, PageKind.Qms) || actions != null
        val verticalPadding = if (compact) 7.dp else 11.dp
        val singleAction = actions == null
        Row(Modifier.fillMaxWidth().then(if (singleAction) Modifier.clickable(role = Role.Button, onClick = open) else Modifier),
            verticalAlignment = if (compact && news) Alignment.CenterVertically else Alignment.Top) {
            Column(Modifier.weight(1f).heightIn(min = 48.dp)
                .then(if (singleAction) Modifier else Modifier.clickable(role = Role.Button, onClick = open))
                .semantics { if (item.unread) stateDescription = "Есть новые сообщения" }
                .padding(start = 16.dp, end = if (actions == null) 16.dp else 4.dp,
                    top = verticalPadding, bottom = verticalPadding), verticalArrangement = Arrangement.Center) {
                if (item.image != null && (!compact || featured) && showImage) {
                    AsyncImage(item.image, null, Modifier.fillMaxWidth().height(if (featured) 190.dp else 160.dp).clip(MaterialTheme.shapes.medium), contentScale = ContentScale.Crop)
                    Spacer(Modifier.height(10.dp))
                }
                val eyebrow = listOf(item.category, if (news) publicationDate(item.metadata) else item.metadata).filter { it.isNotBlank() }.joinToString(" · ")
                if (eyebrow.isNotBlank()) Text(eyebrow, color = if (news) colors.primary else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium)
                Text(
                    item.title,
                    color = foreground,
                    style = if (compact && !featured) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge,
                    fontWeight = when { item.unread || featured -> FontWeight.Bold; news -> FontWeight.SemiBold; else -> FontWeight.Medium },
                )
                if (item.summary.isNotBlank() && !(compact && news)) Text(
                    item.summary, Modifier.padding(top = if (compact) 2.dp else 5.dp),
                    color = colors.onSurfaceVariant, style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    maxLines = if (compact && item.key.kind == PageKind.Topic) 1 else if (compact) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
            }
            if (!featured && compact && news && item.image != null && showImage) {
                AsyncImage(item.image, null, Modifier.padding(end = 10.dp, top = 8.dp, bottom = 8.dp)
                    .size(width = 96.dp, height = 64.dp).clip(MaterialTheme.shapes.medium)
                    .background(colors.surfaceContainerHigh), contentScale = ContentScale.Crop)
            }
            if (actions != null) Box(Modifier.padding(end = 2.dp)) { actions() }
        }
        androidx.compose.material3.HorizontalDivider(Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp))
    }
}

@Composable
private fun ExportPageItem(saving: Boolean, select: () -> Unit) {
    DropdownMenuItem(text = { Text("Сохранить страницу") }, enabled = !saving, onClick = select)
}

@Composable
internal fun TopicOverflow(
    unread: Boolean,
    expanded: Boolean,
    setExpanded: (Boolean) -> Unit,
    enabled: Boolean = true,
    description: String = "Меню темы",
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    IconButton(onClick = { setExpanded(true) }, enabled = enabled) {
        Icon(painterResource(R.drawable.ic_more_vert), description,
            tint = if (unread) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current)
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
    if (cached) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
                .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text("Показана сохранённая страница", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = retry) { Icon(painterResource(R.drawable.ic_refresh), "Повторить") }
            var menu by remember { mutableStateOf(false) }
            Box {
                TopicOverflow(false, menu, { menu = it }, description = "Действия со страницей") {
                    MenuAction("В браузере", { menu = false }, browser)
                }
            }
        }
        return
    }
    val detail = listOfNotNull(
        failure.httpCode?.let { "HTTP $it" },
        failure.millis.takeIf { it > 0 }?.let { "$it мс" },

    ).joinToString(" · ")
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
            .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 16.dp, vertical = 10.dp),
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
private fun DeviceList(page: Page.Listing, open: (PageKey) -> Unit) {
    var query by rememberSaveable(page.title) { mutableStateOf("") }
    val rows = remember(page, query) {
        page.entries.filter { it.title.contains(query.trim(), true) || it.summary.contains(query.trim(), true) }
    }
    androidx.compose.material3.OutlinedTextField(
        value = query, onValueChange = { query = it }, singleLine = true,
        shape = MaterialTheme.shapes.medium, colors = formColors(), label = { Text(page.title + " · " + rows.size + if (page.entries.firstOrNull()?.key?.kind == PageKind.Devices) " брендов" else " моделей") },
        placeholder = { Text(if (page.entries.firstOrNull()?.key?.kind == PageKind.Devices) "Найти производителя" else "Найти модель") },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
            Icon(painterResource(R.drawable.ic_close), "Очистить")
        } },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    )
    LazyColumn(Modifier.fillMaxSize()) {
        if (rows.isEmpty()) item { Text("Ничего не найдено", Modifier.padding(16.dp)) }
        items(rows, key = { it.key.url }) { item ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { open(item.key) }
                .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (item.image != null && LocalReading.current.images) {
                    AsyncImage(item.image, null, Modifier.size(56.dp))
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                    if (item.summary.isNotBlank()) Text(item.summary, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(item.metadata, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(18.dp))
            }
            HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

internal val LocalContacts = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.MutableState<List<Entry>>> {
    error("Missing session")
}

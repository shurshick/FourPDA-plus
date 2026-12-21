package io.github.shurshick.fourpdaplus.ui

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.shurshick.fourpdaplus.FourPdaApp
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.ForumSection
import io.github.shurshick.fourpdaplus.data.PostComposer
import io.github.shurshick.fourpdaplus.data.ComposerTarget
import io.github.shurshick.fourpdaplus.data.PostMode
import io.github.shurshick.fourpdaplus.data.FavoritesRepository
import io.github.shurshick.fourpdaplus.data.FavoriteChange
import io.github.shurshick.fourpdaplus.data.ForumAccount
import io.github.shurshick.fourpdaplus.data.FetchResult
import io.github.shurshick.fourpdaplus.data.forumHome
import kotlinx.coroutines.flow.StateFlow
import io.github.shurshick.fourpdaplus.data.AttachmentDownloader
import io.github.shurshick.fourpdaplus.data.SiteHttp
import io.github.shurshick.fourpdaplus.data.pageClient
import io.github.shurshick.fourpdaplus.data.attachmentLink
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.PageKind
import io.github.shurshick.fourpdaplus.data.Site
import io.github.shurshick.fourpdaplus.data.topicId
import io.github.shurshick.fourpdaplus.data.qmsPage
import java.io.IOException
import kotlinx.coroutines.launch

private enum class Section(val title: String, val icon: Int) {
    News("Новости", R.drawable.ic_news),
    Forum("Форум", R.drawable.ic_forum),
    Favorites("Избранное", R.drawable.ic_favorites),
    Settings("Настройки", R.drawable.ic_settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Shell(
    app: FourPdaApp,
    theme: ThemeChoice,
    onTheme: suspend (ThemeChoice) -> Unit,
    openExternal: (String) -> Unit,
    incoming: StateFlow<PageKey?>,
    onIncomingHandled: () -> Unit,
) {
    val nav = rememberNavController()
    LaunchedEffect(app) { app.auth.restore() }
    val account by app.auth.account.collectAsStateWithLifecycle()
    val incomingPage by incoming.collectAsStateWithLifecycle()
    LaunchedEffect(incomingPage) {
        incomingPage?.let {
            nav.openPage(it)
            onIncomingHandled()
        }
    }
    val active = account
    val accountHttp = remember(active) { active?.http?.let { SiteHttp(pageClient(it)) } ?: app.http }
    val repository = remember(active) {
        active?.let { user ->
            FavoritesRepository({ accountHttp.get(it) }, { user.cookies.memberId() == user.id })
        }
    }
    val favorites: FavoritesModel? = if (repository != null) {
        viewModel(key = "favorites-${active?.http?.hashCode()}",
            factory = viewModelFactory { initializer { FavoritesModel(repository, app.favoriteCache, requireNotNull(active).id) } })
    } else null
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route
    val section = Section.entries.firstOrNull { it.name == route }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var markAll by remember { mutableStateOf(false) }
    var marking by remember { mutableStateOf(false) }
    if (markAll) AlertDialog(
        onDismissRequest = { markAll = false },
        title = { Text("Отметить все разделы прочитанными?") },
        confirmButton = {
            TextButton(onClick = {
                markAll = false
                val user = account ?: return@TextButton
                if (user.cookies.memberId() != user.id || marking) return@TextButton
                marking = true
                scope.launch {
                    try {
                        val url = forumHome.newBuilder().addQueryParameter("act", "auth")
                            .addQueryParameter("action", "markboard").build()
                        val reply = accountHttp.get(url.toString())
                        val message = if (reply is FetchResult.Ok && user.cookies.memberId() == user.id &&
                            !reply.page.html.contains("errorwrap", ignoreCase = true)) {
                            "Запрос выполнен. Списки обновятся при открытии"
                        } else "4PDA не подтвердил отметку прочитанного"
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    } finally { marking = false }
                }
            }) { Text("Отметить") }
        },
        dismissButton = { TextButton(onClick = { markAll = false }) { Text("Отмена") } },
    )
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(section?.title ?: "FourPDA+", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    if (section == null) IconButton(onClick = { nav.popBackStack() }) {
                        Icon(painterResource(R.drawable.ic_back), "Назад")
                    }
                },
                actions = {
                    if (section == Section.News) CategoryMenu { nav.openPage(it) }
                    if (section == Section.Forum) {
                        TextButton(onClick = { nav.navigate("search/0/0") }) { Text("Поиск") }
                        TextButton(onClick = { nav.openPage(qmsPage()) }) { Text("QMS") }
                        TextButton(onClick = { nav.navigate("account") }) { Text(if (account == null) "Войти" else "Аккаунт") }
                    }
                },
            )
        },
        bottomBar = {
            if (section != null) NavigationBar {
                Section.entries.forEach { item ->
                    NavigationBarItem(
                        selected = section == item,
                        onClick = {
                            if (section != item) nav.navigate(item.name) {
                                popUpTo(Section.News.name) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(painterResource(item.icon), null, Modifier.size(24.dp)) },
                        label = { Text(item.title) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            NavHost(nav, Section.News.name, Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                composable(Section.News.name) { RemotePage(app, Site.allNews, nav, openExternal) }
                composable(Section.Forum.name) {
                    Catalog(app, null, { nav.navigate("catalog/$it") }, { nav.openPage(it) }) {
                        TextButton(onClick = { nav.navigate("history") }) { Text("История") }
                        TextButton(onClick = { nav.openPage(Site.mentions) }) { Text("Упоминания") }
                        TextButton(onClick = { nav.openPage(Site.leaders) }) { Text("Администрация") }
                        TextButton(onClick = {
                            nav.openPage(PageKey(PageKind.Rules, forumHome.newBuilder().addQueryParameter("act", "boardrules").build().toString()))
                        }) { Text("Правила") }
                        if (account != null) TextButton(enabled = !marking, onClick = { markAll = true }) { Text("Отметить прочитанным") }
                    }
                }
                composable(Section.Favorites.name) {
                    FavoritesScreen(favorites, { nav.navigate("account") }, { nav.openPage(it) }, openExternal,
                        { nav.navigate("attachments/$it") },
                        { page -> scope.launch { nav.openPage(app.resumeTopic(account, page)) } },
                        { sharePage(context, it) },
                    )
                }
                composable("compose/{mode}/{forum}/{topic}/{post}") { entry ->
                    val activeAccount = account
                    val args = requireNotNull(entry.arguments)
                    val mode = PostMode.valueOf(requireNotNull(args.getString("mode")))
                    val target = ComposerTarget(mode, requireNotNull(args.getString("forum")),
                        args.getString("topic")?.takeUnless { it == "0" }, args.getString("post")?.takeUnless { it == "0" })
                    if (activeAccount == null) {
                        Column(Modifier.padding(20.dp)) {
                            Text("Для отправки сообщения войди в 4PDA.")
                            TextButton(onClick = { nav.navigate("account") }) { Text("Войти") }
                        }
                    } else {
                        val factory = viewModelFactory {
                            initializer { EditorModel(target, activeAccount, PostComposer(accountHttp), app.drafts, context.contentResolver) }
                        }
                        PostEditorScreen(viewModel(key = "editor-${activeAccount.http.hashCode()}", factory = factory),
                            { nav.popBackStack() }) { page ->
                            nav.popBackStack()
                            nav.openPage(page)
                        }
                    }
                }
                composable("history") {
                    HistoryScreen(app.history, account?.id ?: "guest") { nav.openPage(it) }
                }
                composable(
                    "search/{forum}/{topic}?author={author}&posts={posts}",
                    arguments = listOf(
                        navArgument("author") { type = NavType.StringType; defaultValue = "" },
                        navArgument("posts") { type = NavType.BoolType; defaultValue = true },
                    ),
                ) { entry ->
                    val forum = entry.arguments?.getString("forum")?.takeUnless { it == "0" }
                    val topic = entry.arguments?.getString("topic")?.takeUnless { it == "0" }
                    val factory = viewModelFactory { initializer { ForumSearchModel(accountHttp) } }
                    ForumSearchScreen(viewModel(key = "search-${account?.http?.hashCode()}", factory = factory),
                        forum, topic, entry.arguments?.getString("author").orEmpty(),
                        entry.arguments?.getBoolean("posts") ?: true, { nav.openPage(it) }, openExternal)
                }
                composable(Section.Settings.name) {
                    Themes(theme, { nav.navigate("diagnostics") }, { nav.navigate("account") }) {
                        scope.launch {
                            try {
                                onTheme(it)
                            } catch (_: IOException) {
                                Toast.makeText(context, "Не удалось сохранить тему", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                composable("diagnostics") { Diagnostics(viewModel(), { nav.openPage(it) }, { nav.navigate("attachments/1116225") }, openExternal) }
                composable("catalog/{parent}") { entry ->
                    Catalog(app, entry.arguments?.getString("parent"), { nav.navigate("catalog/$it") }, { nav.openPage(it) })
                }
                composable("account") {
                    val factory = viewModelFactory { initializer { AccountModel(app.auth) } }
                    AccountScreen(viewModel(factory = factory)) { nav.openPage(Site.profile(it)) }
                }
                composable("attachments/{topic}") { entry ->
                    val topic = requireNotNull(entry.arguments?.getString("topic"))
                    val active = account
                    val factory = viewModelFactory {
                        initializer {
                            val http = active?.http?.let { SiteHttp(pageClient(it)) } ?: app.http
                            val downloader = active?.http?.let(::AttachmentDownloader) ?: app.downloader
                            AttachmentsModel(topic, null, app.downloads, http, downloader)
                        }
                    }
                    AttachmentsScreen(viewModel(key = "attachments-${active?.http?.hashCode()}", factory = factory),
                        { nav.openPage(it) }, openExternal)
                }
                composable("file/{url}") { entry ->
                    val url = requireNotNull(entry.arguments?.getString("url"))
                    val file = requireNotNull(attachmentLink(Site.HOME, url, ""))
                    val active = account
                    val factory = viewModelFactory {
                        initializer {
                            val downloader = active?.http?.let(::AttachmentDownloader) ?: app.downloader
                            AttachmentsModel(null, file, app.downloads, app.http, downloader)
                        }
                    }
                    AttachmentsScreen(viewModel(key = "file-${active?.http?.hashCode()}", factory = factory),
                        { nav.openPage(it) }, openExternal)
                }
                composable("page/{kind}/{url}") { entry ->
                    val kind = PageKind.valueOf(requireNotNull(entry.arguments?.getString("kind")))
                    val url = requireNotNull(entry.arguments?.getString("url"))
                    RemotePage(app, PageKey(kind, url), nav, openExternal, account, favorites)
                }
            }
        }
    }
}

private fun NavController.openPage(key: PageKey) {
    val current = currentBackStackEntry?.arguments
    if (current?.getString("kind") == key.kind.name && current.getString("url") == key.url) return
    navigate("page/${key.kind}/${Uri.encode(key.url)}")
}

@Composable
private fun RemotePage(
    app: FourPdaApp,
    key: PageKey,
    nav: NavController,
    openExternal: (String) -> Unit,
    account: ForumAccount? = null,
    favorites: FavoritesModel? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var markingSection by remember { mutableStateOf(false) }
    if (key.kind in setOf(PageKind.Mentions, PageKind.Qms) && account == null) {
        Column(Modifier.padding(20.dp)) {
            Text(if (key.kind == PageKind.Mentions) "Войди в 4PDA, чтобы увидеть упоминания."
                else "Войди в 4PDA, чтобы открыть QMS.")
            TextButton(onClick = { nav.navigate("account") }) { Text("Войти") }
        }
        return
    }
    val active = account?.takeUnless { key.kind in setOf(PageKind.Article, PageKind.Feed, PageKind.Rules) }
    val repository = remember(app, active) { active?.let(app::forumPages) ?: app.pages }
    val factory = remember(key, repository) { viewModelFactory { initializer { PageViewModel(key, repository) } } }
    var selected by remember { mutableStateOf<String?>(null) }
    PageScreen(
        viewModel(key = "page-${active?.http?.hashCode()}", factory = factory), key, { nav.openPage(it) }, openExternal,
        openAttachments = { nav.navigate("attachments/$it") },
        openFile = { nav.navigate("file/${Uri.encode(it.url.toString())}") },
        resume = { page -> scope.launch { nav.openPage(app.resumeTopic(account, page)) } },
        share = { sharePage(context, it) },
        favorite = { if (favorites == null) nav.navigate("account") else selected = it },
        search = { forum, topic -> nav.navigate("search/${forum ?: "0"}/${topic ?: "0"}") },
        searchAuthor = { author, posts -> nav.navigate("search/0/0?author=${Uri.encode(author)}&posts=$posts") },
        compose = { target -> nav.navigate("compose/${target.mode}/${target.forum}/${target.topic ?: "0"}/${target.post ?: "0"}") },
        markRead = active?.let { user ->
            { forum, refresh ->
                if (!markingSection && user.cookies.memberId() == user.id) {
                    markingSection = true
                    scope.launch {
                        try {
                            val url = forumHome.newBuilder().addQueryParameter("act", "auth")
                                .addQueryParameter("action", "markforum").addQueryParameter("f", forum)
                                .addQueryParameter("fromforum", forum).build()
                            val reply = SiteHttp(pageClient(user.http)).get(url.toString())
                            if (reply is FetchResult.Ok && user.cookies.memberId() == user.id &&
                                !reply.page.html.contains("errorwrap", ignoreCase = true)) refresh()
                            else Toast.makeText(context, "4PDA не подтвердил отметку прочитанного", Toast.LENGTH_SHORT).show()
                        } finally { markingSection = false }
                    }
                }
            }
        },
    )
    val topic = selected
    if (topic != null && favorites != null) TopicFavoriteDialog(topic, favorites, { selected = null }) { action ->
        selected = null
        favorites.change(action) { success ->
            Toast.makeText(context, if (success) "Избранное сохранено" else "4PDA не подтвердил изменение",
                Toast.LENGTH_LONG).show()
        }
    }
}

private suspend fun FourPdaApp.resumeTopic(account: ForumAccount?, page: PageKey): PageKey {
    val topic = topicId(page.url) ?: return page
    val saved = try { history.get(account?.id ?: "guest", topic) } catch (_: SQLiteException) { null }
    return saved?.let { PageKey(PageKind.Topic, it.url) } ?: page
}

private fun sharePage(context: Context, page: PageKey) {
    val url = Site.link(page.url, page.url) ?: return
    val action = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url.toString())
    context.startActivity(Intent.createChooser(action, "Поделиться ссылкой"))
}

private val categories = listOf(
    "Статьи" to "articles/",
    "Как пользоваться Android" to "tag/how-to-android/",
    "Как пользоваться iOS" to "tag/how-to-ios/",
    "Интервью" to "articles/tag/interview/",
    "Программы для Android" to "software/tag/programs-for-android/",
    "Программы для iOS" to "software/tag/programs-for-ios/",
    "Игры для Android" to "games/tag/games-for-android/",
    "Игры для iOS" to "games/tag/games-for-ios/",
)

@Composable
private fun CategoryMenu(open: (PageKey) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) { Icon(painterResource(R.drawable.ic_category), "Категории новостей") }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            categories.forEach { (label, path) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    expanded = false
                    open(PageKey(PageKind.Feed, Site.HOME + path))
                })
            }
        }
    }
}

@Composable
private fun Catalog(
    app: FourPdaApp,
    parent: String?,
    openSection: (String) -> Unit,
    openPage: (PageKey) -> Unit,
    actions: (@Composable () -> Unit)? = null,
) {
    var sections by remember { mutableStateOf<List<ForumSection>?>(null) }
    LaunchedEffect(app) { sections = app.catalog.sections() }
    val all = sections ?: return
    val children = all.filter { it.parent == parent }
    val parentSection = all.firstOrNull { it.id == parent }
    val parents = remember(all) { all.mapNotNull { it.parent }.toSet() }
    LazyColumn {
        if (actions != null) item { FlowRow(Modifier.padding(horizontal = 8.dp)) { actions() } }
        if (parentSection != null) {
            item { Title(parentSection.title) }
            if (parentSection.hasTopics) item {
                CatalogRow("Темы раздела", "") { openPage(Site.forum(parentSection.id)) }
            }
        }
        items(children, key = { it.id }) { item ->
            CatalogRow(item.title, item.description) {
                if (item.id in parents) openSection(item.id) else openPage(Site.forum(item.id))
            }
        }
    }
}

@Composable
private fun CatalogRow(title: String, description: String, action: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = action)) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (description.isNotBlank()) Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
    }
}

@Composable
private fun Themes(choice: ThemeChoice, openDiagnostics: () -> Unit, openAccount: () -> Unit, select: (ThemeChoice) -> Unit) {
    LazyColumn {
        item { CatalogRow("Аккаунт 4PDA", "Вход и сессия", openAccount) }
        item { Title("Оформление") }
        item { CatalogRow("Проверка соединения", "Запросы 4PDA и сравнение с браузером", openDiagnostics) }
        items(ThemeChoice.entries) { option ->
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = { select(option) })
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = option == choice, onClick = null)
                Text(option.label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

package io.github.shurshick.fourpdaplus.ui

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import androidx.navigation.compose.dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Surface
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.shurshick.fourpdaplus.FourPdaApp
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.ForumSection
import io.github.shurshick.fourpdaplus.preferences
import io.github.shurshick.fourpdaplus.data.PostComposer
import io.github.shurshick.fourpdaplus.data.ComposerTarget
import io.github.shurshick.fourpdaplus.data.PostMode
import io.github.shurshick.fourpdaplus.data.FavoritesRepository
import io.github.shurshick.fourpdaplus.data.FavoriteChange
import io.github.shurshick.fourpdaplus.data.ForumAccount
import io.github.shurshick.fourpdaplus.data.FetchResult
import io.github.shurshick.fourpdaplus.data.forumHome
import kotlinx.coroutines.flow.first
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
import io.github.shurshick.fourpdaplus.data.qmsThreadUrl
import io.github.shurshick.fourpdaplus.data.LocalNote
import io.github.shurshick.fourpdaplus.data.noteId
import java.io.IOException
import kotlinx.coroutines.launch

internal enum class Section(val title: String, val icon: Int, val selectedIcon: Int) {
    News("Главная", R.drawable.nav_home, R.drawable.nav_home_active),
    Forum("Форум", R.drawable.nav_forum, R.drawable.nav_forum_active),
    Favorites("Избранное", R.drawable.nav_favorites, R.drawable.nav_favorites_active),
    Qms("QMS", R.drawable.nav_mail, R.drawable.nav_mail_active),
    Settings("Настройки", R.drawable.nav_settings, R.drawable.nav_settings_active),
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
    LaunchedEffect(app) { app.auth.restore() }
    val account by app.auth.account.collectAsStateWithLifecycle()
    val qmsDrafts = viewModel<QmsDrafts>()
    qmsDrafts.selectSession(account)
    var previousAccount by remember { mutableStateOf<ForumAccount?>(null) }
    LaunchedEffect(account) {
        if (previousAccount != null && previousAccount !== account) app.alerts.clearNotifications()
        previousAccount = account
    }
    val contacts = remember(account) { mutableStateOf(emptyList<io.github.shurshick.fourpdaplus.data.Entry>()) }
    androidx.compose.runtime.CompositionLocalProvider(LocalContacts provides contacts) {
        TabHost { initial ->
            TabContent(app, theme, onTheme, openExternal, incoming, onIncomingHandled, account, qmsDrafts, initial)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabContent(
    app: FourPdaApp,
    theme: ThemeChoice,
    onTheme: suspend (ThemeChoice) -> Unit,
    openExternal: (String) -> Unit,
    incoming: StateFlow<PageKey?>,
    onIncomingHandled: () -> Unit,
    account: ForumAccount?,
    qmsDrafts: QmsDrafts,
    initial: PageKey?,
) {
    val nav = rememberNavController()
    val tabs = LocalTabs.current
    var started by rememberSaveable { mutableStateOf(false) }
    val firstPage = remember { initial }
    LaunchedEffect(nav) {
        if (!started) {
            started = true
            if (firstPage != null) nav.openPage(firstPage)
            else if (incoming.value == null) {
                val start = app.readingSettings().first().start
                if (start != Section.News && nav.currentDestination?.route == Section.News.name) {
                    nav.navigate(start.name) { launchSingleTop = true }
                }
            }
        }
    }
    val openingFlow = remember(app) { app.preferences.favoriteOpening() }
    val favoriteOpening by openingFlow.collectAsStateWithLifecycle(FavoriteOpening.Resume)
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
            FavoritesRepository({ accountHttp.get(it) }, { app.auth.account.value === user && user.cookies.memberId() == user.id })
        }
    }
    val favorites: FavoritesModel? = if (repository != null) {
        viewModel(key = "favorites-${active?.http?.hashCode()}",
            factory = viewModelFactory { initializer { FavoritesModel(repository, app.favoriteCache, requireNotNull(active).id) } })
    } else null
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route
    val section = Section.entries.firstOrNull { it.name == route }
    val pageKind = current?.arguments?.getString("kind")
    val editorRoute = "compose/{mode}/{forum}/{topic}/{post}?nick={nick}"
    val editorOwnBar = route == editorRoute && account != null
    val attachmentsOwnBar = route == "attachments/{topic}" || route == "file/{url}"
    val compactReader = pageKind in setOf(PageKind.Topic.name, PageKind.Article.name, PageKind.Device.name, PageKind.Rules.name) ||
        pageKind == PageKind.Qms.name && current?.arguments?.getString("url")?.let(::qmsThreadUrl) == true
    val toolbarTitle = if (section == Section.News) "FourPDA+" else section?.title ?: when (route) {
        "devices" -> "DevDB"
        "feed" -> "Новости"
        "account" -> "Аккаунт 4PDA"
        "alerts" -> "Уведомления"
        "notes?topic={topic}&title={title}" -> "Заметки"
        "history" -> "История форума"
        "offline" -> "Сохранённые страницы"
        "about" -> "О приложении"
        "reading" -> "Чтение и лента"
        "diagnostics" -> "Проверка соединения"
        "attachments/{topic}", "file/{url}" -> "Вложения"
        "catalog/{parent}" -> "Форум"
        editorRoute -> "Редактор"
        "search/{forum}/{topic}?author={author}&posts={posts}&member={member}" -> when {
            current?.arguments?.getString("topic")?.let { it != "0" } == true -> "Поиск в теме"
            current?.arguments?.getString("forum")?.let { it != "0" } == true -> "Поиск в разделе"
            else -> "Поиск по форуму"
        }
        else -> when (pageKind) {
            PageKind.Devices.name -> "DevDB"
            PageKind.Device.name -> "Устройство"
            PageKind.Feed.name -> "Новости"
            PageKind.Topic.name -> "Тема"
            PageKind.Forum.name -> "Форум"
            PageKind.Profile.name -> "Профиль"
            PageKind.Reputation.name -> "Репутация"
            PageKind.Mentions.name -> "Упоминания"
            PageKind.Article.name -> "Статья"
            PageKind.Rules.name -> "Правила форума"
            PageKind.Writers.name -> "Авторы"
            PageKind.Leaders.name -> "Администрация"
            PageKind.Qms.name -> "QMS"
            else -> "FourPDA+"
        }
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(route, toolbarTitle) { tabs.label(toolbarTitle) }
    var markAll by remember { mutableStateOf(false) }
    var marking by remember { mutableStateOf(false) }
    var forumMenu by remember { mutableStateOf(false) }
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
    val wide = windowWidthDp() >= 680
    val switch: (Section) -> Unit = { destination ->
        if (section != destination) nav.navigate(destination.name) {
            popUpTo(Section.News.name) { saveState = true }
            launchSingleTop = true
            restoreState = destination != Section.News
        }
    }
    val openFavorite: (io.github.shurshick.fourpdaplus.data.Favorite) -> Unit = { item ->
        scope.launch {
            val saved = if (favoriteOpening == FavoriteOpening.Resume) app.savedTopic(account, item.entry.key) else null
            nav.openPage(favoriteOpening.destination(item, saved))
        }
    }
    Scaffold(
        contentColor = MaterialTheme.colorScheme.onBackground,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (route?.startsWith("quick/") != true && !compactReader && !editorOwnBar && !attachmentsOwnBar) TopAppBar(
                expandedHeight = 48.dp,
                title = { Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(androidx.compose.ui.text.buildAnnotatedString {
                        append(toolbarTitle)
                        if (section == Section.News) addStyle(androidx.compose.ui.text.SpanStyle(
                            color = MaterialTheme.colorScheme.primary), length - 1, length)
                    }, style = MaterialTheme.typography.titleLarge,
                    fontWeight = if (section != null) FontWeight.Black else FontWeight.Bold, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface, titleContentColor = MaterialTheme.colorScheme.onSurface, actionIconContentColor = MaterialTheme.colorScheme.onSurface),
                navigationIcon = {
                    if (section == null) IconButton(onClick = { nav.popBackStack() }) {
                        Icon(painterResource(R.drawable.ic_back), "Назад")
                    }
                },
                actions = {
                    if (section == Section.News) {
                        app.backgroundDownload?.takeIf { it.currentOwner }?.let { download ->
                            IconButton(onClick = { nav.navigate(download.route) }) {
                                Icon(painterResource(R.drawable.ic_offline), "Фоновая загрузка", tint = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        IconButton(onClick = { nav.navigate("devices") }) {
                            Icon(painterResource(R.drawable.ic_device), "DevDB", Modifier.size(22.dp))
                        }
                        IconButton(onClick = { nav.openPage(Site.mentions) }) {
                            Icon(painterResource(R.drawable.ic_notify), "Упоминания")
                        }
                    }
                    TabButton()
                    if (route == "feed") CategoryMenu { nav.openPage(it) }
                    if (section == Section.Forum) {
                        IconButton(onClick = { nav.navigate("search/0/0") }) {
                            Icon(painterResource(R.drawable.ic_search), "Поиск")
                        }
                        IconButton(onClick = { nav.navigate("account") }) {
                            Icon(painterResource(R.drawable.ic_account), if (account == null) "Войти" else "Аккаунт")
                        }
                        Box {
                            IconButton(onClick = { forumMenu = true }) {
                                Icon(painterResource(R.drawable.ic_more_vert), "Меню форума")
                            }
                            DropdownMenu(forumMenu, onDismissRequest = { forumMenu = false }) {
                                DropdownMenuItem(text = { Text("Заметки") }, onClick = {
                                    forumMenu = false
                                    nav.navigate("notes")
                                })
                                DropdownMenuItem(text = { Text("Администрация") }, onClick = {
                                    forumMenu = false
                                    nav.openPage(Site.leaders)
                                })
                                DropdownMenuItem(text = { Text("Правила") }, onClick = {
                                    forumMenu = false
                                    nav.openPage(PageKey(PageKind.Rules, forumHome.newBuilder()
                                        .addQueryParameter("act", "boardrules").build().toString()))
                                })
                                if (account != null) DropdownMenuItem(text = { Text("Отметить прочитанным") },
                                    enabled = !marking, onClick = { forumMenu = false; markAll = true })
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (section != null) Column(Modifier.navigationBarsPadding()) {
                if (section == Section.News) androidx.compose.runtime.key(account?.id) {
                    ResumeBar(app.history, account?.id ?: "guest") { nav.openPage(it) }
                }
                if (!wide) AppDock(section, switch)
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding()).background(MaterialTheme.colorScheme.background)
            .padding(top = padding.calculateTopPadding(), start = padding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                end = padding.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)).consumeWindowInsets(padding)
            .background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
            if (wide && section != null) AppRail(section, switch, Modifier.align(Alignment.TopStart))
            NavHost(nav, Section.News.name, Modifier.padding(start = if (wide && section != null) 96.dp else 0.dp).widthIn(max = 760.dp).fillMaxSize(),
                enterTransition = { EnterTransition.None }, exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None }, popExitTransition = { ExitTransition.None },
            ) {
                composable(Section.News.name) {
                    RemotePage(app, Site.allNews, nav, openExternal, home = {
                        HomeHeader(app.history, account?.id ?: "guest", { nav.openPage(it) },
                            { nav.navigate("history") }, favorites, openFavorite, switch)
                    })
                }
                composable("feed") { RemotePage(app, Site.allNews, nav, openExternal) }
                composable(Section.Qms.name) { RemotePage(app, qmsPage(), nav, openExternal, account, favorites) }
                composable("devices") {
                    DeviceCatalog(nav)
                }
                composable(Section.Forum.name) {
                    var tab by rememberSaveable { mutableStateOf(ForumTab.Sections) }
                    val forumState = rememberSaveableStateHolder()
                    Column(Modifier.fillMaxSize()) {
                        ForumTabs(tab) { tab = it }
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                            .background(MaterialTheme.colorScheme.background)) {
                            forumState.SaveableStateProvider(tab.name) {
                                when (tab) {
                                    ForumTab.Sections -> Catalog(app, null, { nav.navigate("catalog/$it") }, { nav.openPage(it) },
                                        account?.id ?: "guest", { tab = ForumTab.History })
                                    ForumTab.Devices -> DeviceCatalog(nav)
                                    ForumTab.Mentions -> RemotePage(app, Site.mentions, nav, openExternal, account, favorites)
                                    ForumTab.History -> HistoryScreen(app.history, account?.id ?: "guest") { nav.openPage(it) }
                                }
                            }
                        }
                    }
                }
                composable(Section.Favorites.name) {
                    Column {
                        LibraryLinks({ nav.navigate("notes") }, { nav.navigate("offline") })
                        FavoritesScreen(favorites, { nav.navigate("account") }, { nav.openPage(it) }, openExternal,
                            { nav.navigate("attachments/$it") },
                            { page -> scope.launch { nav.openPage(app.resumeTopic(account, page)) } },
                            { sharePage(context, it) },
                            { topic, title -> nav.openNotes(topic, title) },
                            openFavorite = openFavorite,
                        )
                    }
                }
                dialog("quick/{forum}/{topic}", dialogProperties = DialogProperties(
                    usePlatformDefaultWidth = false, dismissOnClickOutside = false, dismissOnBackPress = false,
                )) { entry ->
                    val user = account
                    if (user == null) {
                        LaunchedEffect(Unit) { nav.popBackStack() }
                    } else {
                        val args = requireNotNull(entry.arguments)
                        val target = ComposerTarget(PostMode.Reply, requireNotNull(args.getString("forum")),
                            requireNotNull(args.getString("topic")), null)
                        val factory = viewModelFactory {
                            initializer { EditorModel(target, user, PostComposer(accountHttp), app.drafts, context.contentResolver) }
                        }
                        var full by rememberSaveable { mutableStateOf(false) }
                        Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.BottomCenter) {
                            Surface(Modifier.fillMaxWidth().fillMaxHeight(if (full) 1f else .68f),
                                shape = if (full) androidx.compose.ui.graphics.RectangleShape else MaterialTheme.shapes.large) {
                                PostEditorScreen(viewModel(key = "reply-"+user.http.hashCode(), factory = factory),
                                    { nav.popBackStack() }, expand = if (full) null else ({ full = true }),
                                    topicTitle = app.topicTitle(user.id, target.topic)) { page ->
                                    nav.popBackStack()
                                    nav.openPage(page)
                                }
                            }
                        }
                    }
                }
                composable(editorRoute, arguments = listOf(
                    navArgument("nick") { type = NavType.StringType; defaultValue = "" },
                )) { entry ->
                    val activeAccount = account
                    val args = requireNotNull(entry.arguments)
                    val mode = PostMode.valueOf(requireNotNull(args.getString("mode")))
                    val target = ComposerTarget(mode, requireNotNull(args.getString("forum")),
                        args.getString("topic")?.takeUnless { it == "0" }, args.getString("post")?.takeUnless { it == "0" },
                        args.getString("nick")?.takeIf { mode == PostMode.Reply },
                        selectionQuote = entry.savedStateHandle.get<String>("excerpt")?.takeIf { mode == PostMode.Reply })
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
                            { nav.popBackStack() }, topicTitle = app.topicTitle(activeAccount.id, target.topic)) { page ->
                            nav.popBackStack()
                            nav.openPage(page)
                        }
                    }
                }
                composable(
                    "notes?topic={topic}&title={title}",
                    arguments = listOf(
                        navArgument("topic") { type = NavType.StringType; defaultValue = "" },
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { entry ->
                    val topic = entry.arguments?.getString("topic")?.takeIf(::noteId)
                    val title = entry.arguments?.getString("title").orEmpty()
                    val factory = viewModelFactory { initializer { NotesModel(app.notes, app.notesBackup, app.remoteNotes, topic, title) } }
                    NotesScreen(viewModel(factory = factory), app.notes, { nav.openPage(it) }, openExternal)
                }
                composable("history") {
                    HistoryScreen(app.history, account?.id ?: "guest") { nav.openPage(it) }
                }
                composable(
                    "search/{forum}/{topic}?author={author}&posts={posts}&member={member}",
                    arguments = listOf(
                        navArgument("author") { type = NavType.StringType; defaultValue = "" },
                        navArgument("member") { type = NavType.StringType; defaultValue = "" },
                        navArgument("posts") { type = NavType.BoolType; defaultValue = true },
                    ),
                ) { entry ->
                    val forum = entry.arguments?.getString("forum")?.takeUnless { it == "0" }
                    val topic = entry.arguments?.getString("topic")?.takeUnless { it == "0" }
                    val factory = viewModelFactory { initializer { ForumSearchModel(accountHttp) } }
                    ForumSearchScreen(viewModel(key = "search-${account?.http?.hashCode()}", factory = factory),
                        forum, topic, entry.arguments?.getString("author").orEmpty(),
                        entry.arguments?.getBoolean("posts") ?: true, entry.arguments?.getString("member"), { nav.openPage(it) }, openExternal)
                }
                composable(Section.Settings.name) {
                    PreferencesList(theme, account?.name, { nav.navigate("diagnostics") },
                        { nav.navigate("account") }, { nav.navigate("alerts") }, { nav.navigate("notes") },
                        { nav.navigate("offline") }, { nav.navigate("reading") }, { nav.navigate("about") }, favoriteOpening, { choice ->
                            scope.launch {
                                try {
                                    app.preferences.writeFavoriteOpening(choice)
                                } catch (_: IOException) {
                                    Toast.makeText(context, "Не удалось сохранить настройку", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    ) {
                        scope.launch {
                            try {
                                onTheme(it)
                            } catch (_: IOException) {
                                Toast.makeText(context, "Не удалось сохранить тему", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                composable("about") {
                    AboutScreen(openExternal) {
                        nav.openPage(PageKey(PageKind.Rules, forumHome.newBuilder()
                            .addQueryParameter("act", "boardrules").build().toString()))
                    }
                }
                composable("reading") { ReadingSettings() }
                composable("offline") {
                    OfflinePageScreen(account?.id ?: "guest") { href ->
                        val page = Site.link(Site.HOME, href)?.let(Site::destination)
                        if (page == null) openExternal(href) else nav.openPage(page)
                    }
                }
                composable("alerts") {
                    AlertSettingsScreen(app, account) { nav.navigate("account") }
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
                            AttachmentsModel(app, topic, null, http, downloader)
                        }
                    }
                    AttachmentsScreen(viewModel(key = "attachments-${active?.http?.hashCode()}", factory = factory),
                        { nav.openPage(it) }, openExternal, back = { nav.popBackStack() })
                }
                composable("file/{url}") { entry ->
                    val url = requireNotNull(entry.arguments?.getString("url"))
                    val file = requireNotNull(attachmentLink(Site.HOME, url, ""))
                    val active = account
                    val factory = viewModelFactory {
                        initializer {
                            val downloader = active?.http?.let(::AttachmentDownloader) ?: app.downloader
                            AttachmentsModel(app, null, file, app.http, downloader)
                        }
                    }
                    AttachmentsScreen(viewModel(key = "file-${active?.http?.hashCode()}", factory = factory),
                        { nav.openPage(it) }, openExternal, back = { nav.popBackStack() })
                }
                composable("page/{kind}/{url}") { entry ->
                    val kind = PageKind.valueOf(requireNotNull(entry.arguments?.getString("kind")))
                    val url = requireNotNull(entry.arguments?.getString("url"))
                    RemotePage(app, PageKey(kind, url), nav, openExternal, account, favorites, qmsDrafts)
                }
            }
        }
    }
}

private fun NavController.openNotes(topic: String, title: String) {
    navigate("notes?topic=$topic&title=${Uri.encode(title.take(250))}")
}

private fun NavController.openPage(key: PageKey) {
    if (key == Site.allNews) {
        navigate("feed") { launchSingleTop = true }
        return
    }
    if (key.kind == PageKind.Devices && key.url == Site.HOME + "devdb/") {
        navigate("devices") { launchSingleTop = true }
        return
    }
    if (key.kind == PageKind.Attachment) {
        navigate("file/${Uri.encode(key.url)}") { launchSingleTop = true }
        return
    }
    if (key.kind == PageKind.Favorites) {
        navigate(Section.Favorites.name) {
            popUpTo(Section.News.name) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
        return
    }
    val current = currentBackStackEntry?.arguments
    if (current?.getString("kind") == key.kind.name && current.getString("url") == key.url) return
    navigate("page/${key.kind}/${Uri.encode(key.url)}")
}

private fun NavController.closeReader(key: PageKey) {
    val topic = if (key.kind == PageKind.Topic) topicId(key.url) else null
    do {
        val current = currentBackStackEntry?.arguments ?: return
        if (current.getString("kind") != key.kind.name) return
        val url = current.getString("url") ?: return
        if (topic != null && topicId(url) != topic) return
        if (!popBackStack()) return
    } while (topic != null)
}

@Composable
private fun RemotePage(
    app: FourPdaApp,
    key: PageKey,
    nav: NavController,
    openExternal: (String) -> Unit,
    account: ForumAccount? = null,
    favorites: FavoritesModel? = null,
    drafts: QmsDrafts? = null,
    home: (@Composable () -> Unit)? = null,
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
    val active = account?.takeUnless { key.kind in setOf(PageKind.Article, PageKind.Feed, PageKind.Rules, PageKind.Devices, PageKind.Device) }
    val repository = remember(app, active) { active?.let(app::forumPages) ?: app.pages }
    val factory = remember(key, repository, drafts) {
        viewModelFactory {
            initializer {
                if (drafts != null && key.kind == PageKind.Qms && qmsThreadUrl(key.url)) {
                    PageViewModel(key, repository, drafts.field(key), app)
                } else PageViewModel(key, repository, app = app)
            }
        }
    }
    var selected by remember { mutableStateOf<String?>(null) }
    val noteEditor = viewModel<NoteEditorModel>(key = "note-${account?.id}-${key.url}")
    NoteEditorDialog(noteEditor, app.notes) {
        Toast.makeText(context.applicationContext, "Заметка сохранена", Toast.LENGTH_SHORT).show()
    }
    PageScreen(
        viewModel(key = "page-${active?.http?.hashCode()}-${key.url}", factory = factory), key, { nav.openPage(it) }, openExternal,
        owner = account?.id ?: "guest", home = home, back = { nav.closeReader(key) },
        quickReply = active?.let { { forum, topic -> nav.navigate("quick/$forum/$topic") } },
        openAttachments = { nav.navigate("attachments/$it") },
        openFile = { nav.navigate("file/${Uri.encode(it.url.toString())}") },
        resume = { page -> scope.launch { nav.openPage(app.resumeTopic(account, page)) } },
        share = { sharePage(context, it) },
        favorite = { if (favorites == null) nav.navigate("account") else selected = it },
        notes = { topic, title -> nav.openNotes(topic, title) },
        addNote = noteEditor::open,
        search = { forum, topic -> nav.navigate("search/${forum ?: "0"}/${topic ?: "0"}") },
        searchAuthor = { id, author, posts -> nav.navigate("search/0/0?author=${Uri.encode(author)}&posts=$posts&member=$id") },
        compose = { target ->
            nav.navigate("compose/${target.mode}/${target.forum}/${target.topic ?: "0"}/${target.post ?: "0"}?nick=${Uri.encode(target.nick.orEmpty())}")
            target.selectionQuote?.let { nav.currentBackStackEntry?.savedStateHandle?.set("excerpt", it) }
        },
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

private suspend fun FourPdaApp.resumeTopic(account: ForumAccount?, page: PageKey): PageKey =
    savedTopic(account, page) ?: page

@Composable
private fun FourPdaApp.topicTitle(owner: String, topic: String?): String? =
    androidx.compose.runtime.produceState<String?>(null, owner, topic) {
        value = if (topic == null) null else try { history.get(owner, topic)?.title } catch (_: SQLiteException) { null }
    }.value

private suspend fun FourPdaApp.savedTopic(account: ForumAccount?, page: PageKey): PageKey? {
    val topic = topicId(page.url) ?: return null
    val saved = try { history.get(account?.id ?: "guest", topic) } catch (_: SQLiteException) { null }
    return saved?.let { PageKey(PageKind.Topic, it.url) }
}

private fun sharePage(context: Context, page: PageKey) {
    val url = Site.link(page.url, page.url) ?: return
    val action = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url.toString())
    context.startActivity(Intent.createChooser(action, "Поделиться ссылкой"))
}

internal val categories = listOf(
    "Смартфоны" to "tag/smartphones/",
    "Ноутбуки" to "tag/laptops/",
    "Аудио" to "tag/audio/",
    "Компьютеры" to "tag/pc/",
    "Бытовая техника" to "tag/appliances/",
    "Обзоры" to "reviews/",
    "Обзоры смартфонов" to "reviews/smartphones/",
    "Обзоры планшетов" to "reviews/tablets/",
    "Обзоры часов" to "reviews/smart-watches/",
    "Обзоры аксессуаров" to "reviews/accessories/",
    "Обзоры ноутбуков" to "reviews/laptops/",
    "Обзоры аудио" to "reviews/audio/",
    "Игры" to "games/",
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
internal fun CategoryMenu(open: (PageKey) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) { Icon(painterResource(R.drawable.ic_category), "Категории новостей") }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            categories.forEachIndexed { index, (label, path) ->
                if (index in listOf(5, 12, 17)) androidx.compose.material3.HorizontalDivider()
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
    owner: String = "guest",
    history: (() -> Unit)? = null,
) {
    var sections by remember { mutableStateOf<List<ForumSection>?>(null) }
    LaunchedEffect(app) { sections = app.catalog.sections() }
    val all = sections ?: return
    val children = all.filter { it.parent == parent }
    val parentSection = all.firstOrNull { it.id == parent }
    val groups = remember(all) { all.groupBy { it.parent } }
    var query by rememberSaveable(parent) { mutableStateOf("") }
    val visible = if (query.isBlank()) children else all.filter { it.title.contains(query.trim(), ignoreCase = true) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()
    LazyColumn(state = list) {
        if (parent == null && history != null) {
            item {
                var searching by rememberSaveable { mutableStateOf(false) }
                if (searching || query.isNotEmpty()) SearchField("Найти раздел", query,
                    close = { searching = false }) { query = it }
                else Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Каталог", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { scope.launch { list.animateScrollToItem(2) } }) { Text("Все разделы") }
                    IconButton(onClick = { searching = true }) { Icon(painterResource(R.drawable.ic_search), "Найти раздел") }
                }
            }
            if (query.isBlank()) item {
                ForumShortcuts(app, children, owner, openSection, openPage, history)
            }
            item { SectionHeading(if (query.isBlank()) "Все разделы" else "Найдено: " + visible.size) }
        }
        if (parentSection != null) {
            item { Title(parentSection.title) }
            if (parentSection.hasTopics) item {
                CatalogRow("Темы раздела", "") { openPage(Site.forum(parentSection.id)) }
            }
        }
        items(visible, key = { it.id }) { item ->
            val sectionsBelow = groups[item.id].orEmpty()
            val summary = if (parent == null && LocalReading.current.subsections && item.description.isBlank()) {
                sectionsBelow.take(3).joinToString("  ·  ") { it.title }
            } else item.description
            CatalogRow(item.title, summary, leading = if (LocalReading.current.forumImages) ({ ForumSectionIcon(item) }) else null, preview = parent == null) {
                if (sectionsBelow.isNotEmpty()) openSection(item.id) else openPage(Site.forum(item.id))
            }
        }
    }
}

@Composable
private fun CatalogRow(title: String, description: String, leading: (@Composable () -> Unit)? = null, preview: Boolean = false, action: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).clickable(role = Role.Button, onClick = action)
            .padding(horizontal = 11.dp, vertical = if (leading == null) 14.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (description.isNotBlank()) Text(description, Modifier.padding(top = 2.dp),
                maxLines = if (preview) 1 else Int.MAX_VALUE, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
        Icon(painterResource(R.drawable.ic_chevron_right), null,
            Modifier.padding(start = 8.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    androidx.compose.material3.HorizontalDivider(Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun PreferencesList(
    choice: ThemeChoice,
    account: String?,
    openDiagnostics: () -> Unit,
    openAccount: () -> Unit,
    openAlerts: () -> Unit,
    openNotes: () -> Unit,
    openOfflinePages: () -> Unit,
    openReading: () -> Unit,
    openAbout: () -> Unit,
    favoriteOpening: FavoriteOpening,
    selectFavoriteOpening: (FavoriteOpening) -> Unit,
    select: (ThemeChoice) -> Unit,
) {
    var showThemes by rememberSaveable { mutableStateOf(false) }
    var chooseFavoriteOpening by rememberSaveable { mutableStateOf(false) }
    LazyColumn {
        item { SectionHeading("Личное") }
        item { CatalogRow("Аккаунт 4PDA", account ?: "Войти в форум", leading = { SectionGlyph(R.drawable.ic_account) }, action = openAccount) }
        item { CatalogRow("Уведомления", "QMS, упоминания и избранное", leading = { SectionGlyph(R.drawable.ic_notify) }, action = openAlerts) }
        item { SectionHeading("Интерфейс и навигация") }
        item { CatalogRow("Тема оформления", choice.label, leading = { SectionGlyph(R.drawable.ic_palette) }) { showThemes = true } }
        item { CatalogRow("Чтение и лента", "Текст, изображения и экран", leading = { SectionGlyph(R.drawable.ic_news) }, action = openReading) }
        item { CatalogRow("Открывать темы из избранного", favoriteOpening.label, leading = { SectionGlyph(R.drawable.ic_favorites) }) { chooseFavoriteOpening = true } }
        item { SectionHeading("Библиотека") }
        item { CatalogRow("Заметки", "Синхронизация и резервные копии", leading = { SectionGlyph(R.drawable.ic_note) }, action = openNotes) }
        item { CatalogRow("Сохранённые страницы", "Открыть HTML без сети", leading = { SectionGlyph(R.drawable.ic_offline) }, action = openOfflinePages) }
        item { SectionHeading("Поддержка") }
        item { CatalogRow("О приложении", "Обновления, помощь и правила", leading = { SectionGlyph(R.drawable.category_admin) }, action = openAbout) }
        item { CatalogRow("Проверка соединения", "Запросы 4PDA и сравнение с браузером", leading = { SectionGlyph(R.drawable.category_navigation) }, action = openDiagnostics) }
    }
    if (chooseFavoriteOpening) AlertDialog(
        onDismissRequest = { chooseFavoriteOpening = false },
        title = { Text("Открывать темы из избранного") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                for (option in FavoriteOpening.entries) Row(
                    Modifier.fillMaxWidth().selectable(selected = option == favoriteOpening, role = Role.RadioButton, onClick = {
                        selectFavoriteOpening(option)
                        chooseFavoriteOpening = false
                    }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = option == favoriteOpening, onClick = null, modifier = Modifier.padding(12.dp))
                    Text(option.label, Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { chooseFavoriteOpening = false }) { Text("Закрыть") } },
    )
    if (showThemes) AlertDialog(
        onDismissRequest = { showThemes = false },
        title = { Text("Тема оформления") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                for (option in ThemeChoice.entries) Row(
                    Modifier.fillMaxWidth().selectable(selected = option == choice, role = Role.RadioButton, onClick = {
                        select(option)
                        showThemes = false
                    }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = option == choice, onClick = null, modifier = Modifier.padding(12.dp))
                    Text(option.label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = { TextButton(onClick = { showThemes = false }) { Text("Закрыть") } },
    )
}

@Composable
private fun DeviceCatalog(nav: NavController) {
    LazyColumn {
        items(io.github.shurshick.fourpdaplus.data.deviceTypes.keys.toList()) { type ->
            val icon = when (type) {
                "phones" -> R.drawable.category_phone
                "smartwatch" -> R.drawable.category_watch
                "ebook" -> R.drawable.ic_news
                else -> R.drawable.category_devices
            }
            CatalogRow(io.github.shurshick.fourpdaplus.data.deviceTypes.getValue(type), "",
                leading = { Icon(painterResource(icon), null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary) }) {
                nav.openPage(PageKey(PageKind.Devices, Site.HOME + "devdb/$type/all"))
            }
        }
    }
}

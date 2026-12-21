package io.github.shurshick.fourpdaplus.ui

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.shurshick.fourpdaplus.FourPdaApp
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.ForumSection
import io.github.shurshick.fourpdaplus.data.AttachmentDownloader
import io.github.shurshick.fourpdaplus.data.SiteHttp
import io.github.shurshick.fourpdaplus.data.pageClient
import io.github.shurshick.fourpdaplus.data.attachmentLink
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.PageKind
import io.github.shurshick.fourpdaplus.data.Site
import java.io.IOException
import kotlinx.coroutines.launch

private enum class Section(val title: String, val icon: Int) {
    News("Новости", R.drawable.ic_news),
    Forum("Форум", R.drawable.ic_forum),
    Settings("Настройки", R.drawable.ic_settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Shell(app: FourPdaApp, theme: ThemeChoice, onTheme: suspend (ThemeChoice) -> Unit, openExternal: (String) -> Unit) {
    val nav = rememberNavController()
    LaunchedEffect(app) { app.auth.restore() }
    val account by app.auth.account.collectAsStateWithLifecycle()
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route
    val section = Section.entries.firstOrNull { it.name == route }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
                    if (section == Section.Forum) androidx.compose.material3.TextButton(onClick = { nav.navigate("account") }) {
                        Text(if (account == null) "Войти" else "Аккаунт")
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
                    Catalog(app, null, { nav.navigate("catalog/$it") }, { nav.openPage(it) })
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
                    AccountScreen(viewModel(factory = factory))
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
                    RemotePage(app, PageKey(kind, url), nav, openExternal)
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
private fun RemotePage(app: FourPdaApp, key: PageKey, nav: NavController, openExternal: (String) -> Unit) {
    val factory = remember(key) { viewModelFactory { initializer { PageViewModel(key, app.pages) } } }
    PageScreen(
        viewModel(factory = factory), key, { nav.openPage(it) }, openExternal,
        openAttachments = { nav.navigate("attachments/$it") },
        openFile = { nav.navigate("file/${Uri.encode(it.url.toString())}") },
    )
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
private fun Catalog(app: FourPdaApp, parent: String?, openSection: (String) -> Unit, openPage: (PageKey) -> Unit) {
    var sections by remember { mutableStateOf<List<ForumSection>?>(null) }
    LaunchedEffect(app) { sections = app.catalog.sections() }
    val all = sections ?: return
    val children = all.filter { it.parent == parent }
    val parentSection = all.firstOrNull { it.id == parent }
    val parents = remember(all) { all.mapNotNull { it.parent }.toSet() }
    LazyColumn {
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

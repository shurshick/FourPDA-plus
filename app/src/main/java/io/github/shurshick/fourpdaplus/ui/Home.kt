package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.*
import io.github.shurshick.fourpdaplus.FourPdaApp
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.*

@Composable
internal fun HomeHeader(history: TopicHistory, owner: String, open: (PageKey) -> Unit,
    historyPage: () -> Unit, news: () -> Unit, favorites: FavoritesModel?,
    openFavorite: (Favorite) -> Unit, switch: (Section) -> Unit) = key(owner) {
    val visits by remember(history, owner) { history.observe(owner) }.collectAsStateWithLifecycle(emptyList())
    val recent = if (LocalReading.current.showRecent) visits.take(3) else emptyList()
    val colors = MaterialTheme.colorScheme
    val tabs = LocalTabs.current
    val saved by produceState(emptyList<Favorite>(), favorites) {
        value = favorites?.preview().orEmpty().filter { it.entry.key.kind == PageKind.Topic }.take(2)
    }
    val contacts = LocalContacts.current.value
    LazyRow(Modifier.fillMaxWidth().background(spaceColor()), contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        item { HeaderChip("Главная", R.drawable.nav_home_active, true, tabs.show) }
        tabs.otherTabs.forEach { (id, title) ->
            item(key = id) { HeaderChip(title, R.drawable.ic_tabs, false) { tabs.select(id) } }
        }
        item { HeaderChip("Новая вкладка", R.drawable.ic_compose) { tabs.open(null) } }
    }
    val top = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    Column(Modifier.fillMaxWidth().background(spaceColor()).background(colors.background, top)
        .padding(start = 12.dp, end = 12.dp, top = 11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        recent.firstOrNull()?.let { last ->
            Surface(onClick = { open(PageKey(PageKind.Topic, last.url)) }, shape = MaterialTheme.shapes.extraLarge,
                color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(painterResource(R.drawable.ic_history), null, Modifier.size(16.dp))
                            Text("Продолжить чтение", style = MaterialTheme.typography.labelMedium)
                        }
                        Text(last.title, Modifier.padding(vertical = 3.dp), style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(visitDate(last.openedAt), style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(painterResource(R.drawable.ic_forward), null, Modifier.size(36.dp)
                        .background(colors.primary, androidx.compose.foundation.shape.CircleShape).padding(8.dp),
                        tint = colors.onPrimary)
                }
            }
        }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpaceTile("Форум", "Разделы и темы", R.drawable.nav_forum, 0, Modifier.weight(1f)) { switch(Section.Forum) }
            SpaceTile("QMS", "Личные сообщения", R.drawable.nav_mail, 1, Modifier.weight(1f),
                contacts.sumOf { it.unreadCount }) { switch(Section.Qms) }
        }
    }
    if (saved.isNotEmpty()) {
        SectionHeading("В избранном", "Все темы") { switch(Section.Favorites) }
        Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = MaterialTheme.shapes.large) {
            Column {
                saved.forEachIndexed { index, item ->
                    MiniTopic(item.entry.title, item.entry.summary.substringAfterLast(" > "), index,
                        item.entry.unread, item.entry.unreadCount) { openFavorite(item) }
                }
            }
        }
    }
    if (recent.isNotEmpty()) {
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { SpaceLink("Вся история", R.drawable.ic_history, historyPage) }
            recent.drop(1).forEach { visit ->
                item { SpaceLink(visit.title, R.drawable.nav_forum) { open(PageKey(PageKind.Topic, visit.url)) } }
            }
        }
    }
    SectionHeading("Новости", "Все новости", news)
}

@Composable
internal fun SpaceLink(label: String, icon: Int, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.widthIn(max = 185.dp).heightIn(min = 48.dp).clickable(onClick = action),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.background(colors.surface, MaterialTheme.shapes.extraLarge)
            .padding(horizontal = 10.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(16.dp), tint = colors.primary)
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = colors.onSurface)
        }
    }
}

@Composable
internal fun SpaceTile(title: String, detail: String, icon: Int?, tone: Int, modifier: Modifier,
    count: Int = 0, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxHeight().background(tileColor(tone), MaterialTheme.shapes.large)
        .clickable(onClick = action).padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Icon(painterResource(icon), null, Modifier.size(21.dp), tint = colors.onSurface)
            Spacer(Modifier.weight(1f))
            if (count > 0) Text(count.toString(), Modifier.background(colors.surface, MaterialTheme.shapes.large)
                .padding(horizontal = 7.dp, vertical = 1.dp), style = MaterialTheme.typography.labelMedium)
            else Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(16.dp), tint = colors.onSurface)
        }
        Text(title, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
internal fun MiniTopic(title: String, detail: String, tone: Int, unread: Boolean = false, count: Int = 0, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = open).padding(horizontal = 11.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(if (unread) R.drawable.nav_forum_active else R.drawable.nav_forum), null,
            Modifier.size(34.dp).background(tileColor(tone + 2), MaterialTheme.shapes.medium).padding(7.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (count > 0) Badge(containerColor = colors.primary) { Text(count.toString()) }
        else if (unread) Spacer(Modifier.size(8.dp).background(colors.primary, androidx.compose.foundation.shape.CircleShape))
        Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
internal fun SectionHeading(title: String, label: String? = null, action: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp).heightIn(min = 36.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }.padding(vertical = 6.dp),
            style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        if (label != null && action != null) TextButton(onClick = action) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(16.dp))
        }
    }
}

private val shortcuts = listOf("Смартфоны", "Обзоры", "Игры", "Статьи", "Ноутбуки", "Аудио")
    .map { name -> categories.first { it.first == name } }

@Composable
internal fun NewsShortcuts(showMenu: Boolean, open: (PageKey) -> Unit, query: String, change: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ListFilter("Поиск новостей", query, change) { open(newsSearch(it)) }
        if (showMenu) CategoryMenu(open)
        LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(end = 10.dp, start = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((name, path) in shortcuts) {
                item {
                    TextButton(onClick = { open(PageKey(PageKind.Feed, Site.HOME + path)) },
                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(name, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryLinks(notes: () -> Unit, offline: () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton(onClick = notes) {
            Icon(painterResource(R.drawable.ic_note), null, Modifier.size(18.dp))
            Text("Заметки", Modifier.padding(start = 6.dp))
        }
        TextButton(onClick = offline) {
            Icon(painterResource(R.drawable.ic_offline), null, Modifier.size(18.dp))
            Text("Сохранённые страницы", Modifier.padding(start = 6.dp))
        }
    }
}

internal fun publicationDate(raw: String): String {
    if (raw.length != 10) return raw
    val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply { isLenient = false }
        .parse(raw, java.text.ParsePosition(0)) ?: return raw
    return java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.forLanguageTag("ru")).format(date)
}

@Composable
internal fun ForumShortcuts(app: FourPdaApp, sections: List<ForumSection>, owner: String,
    openSection: (String) -> Unit, openPage: (PageKey) -> Unit, history: () -> Unit, catalog: () -> Unit) {
    val visits by remember(owner) { app.history.observe(owner) }.collectAsStateWithLifecycle(emptyList())
    val shortcuts = remember(sections) {
        listOf("281", "607", "763", "103").mapNotNull { id -> sections.find { it.id == id } }
    }
    SectionHeading("Быстрый доступ", "Каталог", catalog)
    shortcuts.chunked(2).forEachIndexed { index, pair ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEachIndexed { column, section ->
                val label = when (section.id) {
                    "607" -> "Компьютеры"
                    "103" -> "Мультимедиа"
                    else -> section.title
                }
                SpaceTile(label, "", if (LocalReading.current.forumImages) forumGlyph(section) else null,
                    listOf(0, 2, 1, 3)[index * 2 + column], Modifier.weight(1f)) { openSection(section.id) }
            }
        }
    }
    if (visits.isNotEmpty() && LocalReading.current.showRecent) {
        SectionHeading("Недавние темы", "Вся история", history)
        Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = MaterialTheme.shapes.large) {
            Column {
                visits.take(4).forEachIndexed { index, item ->
                    MiniTopic(item.title, visitDate(item.openedAt), index) { openPage(PageKey(PageKind.Topic, item.url)) }
                }
            }
        }
    }
}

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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.*

@Composable
internal fun ResumeBar(history: TopicHistory, owner: String, open: (PageKey) -> Unit) {
    if (!LocalReading.current.showRecent) return
    val visits by remember(history, owner) { history.observe(owner) }.collectAsStateWithLifecycle(emptyList())
    val last = visits.firstOrNull() ?: return
    val colors = MaterialTheme.colorScheme
    Surface(onClick = { open(PageKey(PageKind.Topic, last.url)) },
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.small, color = colors.primaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(R.drawable.ic_history), null, Modifier.size(22.dp), tint = colors.primary)
            Column(Modifier.weight(1f)) {
                Text("Продолжить чтение", style = MaterialTheme.typography.titleSmall)
                Text(last.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(painterResource(R.drawable.ic_forward), null, Modifier.size(22.dp), tint = colors.primary)
        }
    }
}

@Composable
internal fun HomeHeader(history: TopicHistory, owner: String, open: (PageKey) -> Unit,
    historyPage: () -> Unit, favorites: FavoritesModel?,
    openFavorite: (Favorite) -> Unit, switch: (Section) -> Unit) = key(owner) {
    val visits by remember(history, owner) { history.observe(owner) }.collectAsStateWithLifecycle(emptyList())
    val recent = if (LocalReading.current.showRecent) visits.take(3) else emptyList()
    val tabs = LocalTabs.current
    val saved by produceState(emptyList<Favorite>(), favorites) {
        value = favorites?.preview().orEmpty().filter { it.entry.key.kind == PageKind.Topic }.take(2)
    }
    if (tabs.otherTabs.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
        tabs.otherTabs.forEach { (id, title) ->
            item(key = id) { HeaderChip(title, R.drawable.ic_tabs) { tabs.select(id) } }
        }
        item { HeaderChip("Новая вкладка", R.drawable.ic_compose) { tabs.open(null) } }
    }
    if (saved.isNotEmpty()) {
        SectionHeading("В избранном", "Все темы") { switch(Section.Favorites) }
        Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = MaterialTheme.shapes.large) {
            Column {
                saved.forEach { item ->
                    MiniTopic(item.entry.title, item.entry.summary.substringAfterLast(" > "),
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
internal fun MiniTopic(title: String, detail: String, unread: Boolean = false, count: Int = 0, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = open).padding(horizontal = 11.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (unread) Spacer(Modifier.size(8.dp).background(colors.primary, androidx.compose.foundation.shape.CircleShape))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (count > 0) Badge(containerColor = colors.primary) { Text(count.toString()) }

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

private val shortcuts = listOf("Обзоры", "Статьи", "Смартфоны", "Игры", "Ноутбуки", "Аудио")
    .map { name -> categories.first { it.first == name } }

@Composable
internal fun NewsShortcuts(allNews: (() -> Unit)?, open: (PageKey) -> Unit, query: String, change: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(end = 10.dp, start = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (allNews != null) item {
                Column(Modifier.clickable(onClick = allNews).semantics { contentDescription = "Все новости" },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.height(45.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                        Text("Новости", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Box(Modifier.width(80.dp).height(3.dp).background(MaterialTheme.colorScheme.primary))
                }
            }
            for ((name, path) in shortcuts) {
                item {
                    TextButton(onClick = { open(PageKey(PageKind.Feed, Site.HOME + path)) },
                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(name, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        if (allNews != null) CategoryMenu(open)
        ListFilter("Поиск новостей", query, change) { open(newsSearch(it)) }
    }
    HorizontalDivider()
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
    openSection: (String) -> Unit, openPage: (PageKey) -> Unit, history: () -> Unit) {
    val visits by remember(owner) { app.history.observe(owner) }.collectAsStateWithLifecycle(emptyList())
    val shortcuts = remember(sections) {
        listOf("281", "295", "607", "763", "103").mapNotNull { id -> sections.find { it.id == id } }
    }
    for (section in shortcuts) {
        val label = when (section.id) {
            "607" -> "Компьютеры"
            "103" -> "Мультимедиа"
            else -> section.title
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { openSection(section.id) }
            .padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (LocalReading.current.forumImages) Icon(painterResource(forumGlyph(section)), null,
                Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(18.dp))
        }
        HorizontalDivider(Modifier.padding(start = 56.dp, end = 16.dp))
    }

    if (visits.isNotEmpty() && LocalReading.current.showRecent) {
        SectionHeading("Недавние темы", "Вся история", history)
        Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = MaterialTheme.shapes.large) {
            Column {
                visits.take(4).forEach { item ->
                    MiniTopic(item.title, visitDate(item.openedAt)) { openPage(PageKey(PageKind.Topic, item.url)) }
                }
            }
        }
    }
}

package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.*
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
    historyPage: () -> Unit, news: () -> Unit) = key(owner) {
    val visits by remember(history, owner) { history.observe(owner) }.collectAsStateWithLifecycle(emptyList())
    val colors = MaterialTheme.colorScheme
    val recent = if (LocalReading.current.showRecent) visits.take(3) else emptyList()
    recent.firstOrNull()?.let { last ->
        Column(Modifier.fillMaxWidth().background(colors.surface)) {
            SectionHeading("Продолжить чтение", "Вся история", historyPage)
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp)
                .clickable { open(PageKey(PageKind.Topic, last.url)) }
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 14.dp)) {
                    Text(last.title, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(visitDate(last.openedAt), Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Icon(painterResource(R.drawable.ic_forward), null, Modifier.size(36.dp)
                    .background(colors.primary, androidx.compose.foundation.shape.CircleShape).padding(8.dp),
                    tint = colors.onPrimary)
            }
            if (recent.size > 1) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
                LazyRow(contentPadding = PaddingValues(horizontal = 10.dp)) {
                    recent.drop(1).forEach { visit ->
                        item {
                            Row(Modifier.widthIn(max = 220.dp).heightIn(min = 48.dp)
                                .clickable { open(PageKey(PageKind.Topic, visit.url)) }.padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(painterResource(R.drawable.ic_history), null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                                Text(visit.title, Modifier.padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
    SectionHeading("Новости", "Все новости", news)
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

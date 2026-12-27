package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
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
    val wide = windowWidthDp() >= 680
    val resume: @Composable () -> Unit = {
        recent.firstOrNull()?.let { last ->
            Surface(onClick = { open(PageKey(PageKind.Topic, last.url)) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                color = Color(0xFF142E46), contentColor = Color.White, shape = MaterialTheme.shapes.large) {
                val illustrated = windowWidthDp() >= 350 && androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.15f
                Box {
                    if (illustrated) androidx.compose.foundation.Image(painterResource(R.drawable.reading_art), null,
                        Modifier.align(Alignment.CenterEnd).padding(end = 4.dp).size(84.dp))
                    Column(Modifier.padding(start = 16.dp, end = if (illustrated) 86.dp else 14.dp, top = 11.dp, bottom = 11.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ic_history), null, Modifier.size(16.dp), tint = Color(0xFF82E8D7))
                            Text("Продолжить чтение", Modifier.padding(start = 6.dp),
                                style = MaterialTheme.typography.labelLarge, color = Color(0xFF82E8D7))
                        }
                        Text(last.title, Modifier.padding(vertical = 5.dp), style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(visitDate(last.openedAt), Modifier.weight(1f), color = Color(0xFFC5D7E5), style = MaterialTheme.typography.bodySmall)
                            Icon(painterResource(R.drawable.ic_forward), null, Modifier.size(19.dp))
                        }
                    }
                }
            }
        }
    }
    val others: @Composable () -> Unit = {
        if (recent.size > 1) {
            SectionHeading("Недавние темы", "Вся история", historyPage)
            recent.drop(1).forEach { visit ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable { open(PageKey(PageKind.Topic, visit.url)) }.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = colors.primaryContainer, shape = MaterialTheme.shapes.small) {
                        Icon(painterResource(R.drawable.ic_forum), null, Modifier.padding(7.dp).size(18.dp),
                            tint = colors.onPrimaryContainer)
                    }
                    Text(visit.title, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 2,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                }
                HorizontalDivider(Modifier.padding(start = 60.dp, end = 16.dp), color = colors.outlineVariant)
            }
        }
    }
    if (wide && recent.size > 1) Row {
        Column(Modifier.weight(1f)) { resume() }
        Column(Modifier.weight(1f)) { others() }
    } else { resume(); others() }
    if (recent.isNotEmpty()) Spacer(Modifier.height(6.dp))
    SectionHeading("Новости", "Все новости", news)
}

@Composable
private fun SectionHeading(title: String, label: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        TextButton(onClick = action) {
            Text(label)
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
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((name, path) in shortcuts) {
                item {
                    FilledTonalButton(shape = MaterialTheme.shapes.medium, onClick = { open(PageKey(PageKind.Feed, Site.HOME + path)) },
                        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 4.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface)) { Text(name) }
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

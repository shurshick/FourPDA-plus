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
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                color = Color(0xFF173F88), contentColor = Color.White, shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 13.dp)) {
                    Text("Продолжить чтение", style = MaterialTheme.typography.labelLarge, color = Color(0xFFD8E7FF))
                    Text(last.title, Modifier.padding(vertical = 7.dp), style = MaterialTheme.typography.titleLarge,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(visitDate(last.openedAt), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Text("К теме", style = MaterialTheme.typography.labelLarge)
                        Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(18.dp))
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
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
        }
    }
    if (wide && recent.size > 1) Row {
        Column(Modifier.weight(1f)) { resume() }
        Column(Modifier.weight(1f)) { others() }
    } else { resume(); others() }
    SectionHeading("Новости", "Все новости", news)
}

@Composable
private fun SectionHeading(title: String, label: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        TextButton(onClick = action) {
            Text(label)
            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun NewsShortcuts(open: (PageKey) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) {
        for ((name, path) in categories.filter { it.first in setOf("Смартфоны", "Обзоры", "Игры", "Статьи") }) {
            item { TextButton(onClick = { open(PageKey(PageKind.Feed, Site.HOME + path)) }) { Text(name) } }
        }
    }
}

@Composable
internal fun LibraryLinks(notes: () -> Unit, offline: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton(onClick = notes) { Text("Заметки") }
        TextButton(onClick = offline) { Text("Сохранённые страницы") }
    }
}

internal fun publicationDate(raw: String): String {
    if (raw.length != 10) return raw
    val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply { isLenient = false }
        .parse(raw, java.text.ParsePosition(0)) ?: return raw
    return java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.forLanguageTag("ru")).format(date)
}

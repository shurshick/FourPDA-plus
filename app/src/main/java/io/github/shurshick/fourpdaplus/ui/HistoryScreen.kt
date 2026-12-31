package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import io.github.shurshick.fourpdaplus.R
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.shurshick.fourpdaplus.data.Entry
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.PageKind
import io.github.shurshick.fourpdaplus.data.TopicHistory
import kotlinx.coroutines.launch

@Composable
internal fun HistoryScreen(history: TopicHistory, owner: String, open: (PageKey) -> Unit) = androidx.compose.runtime.key(owner) {
    val source = remember(history, owner) { history.observe(owner) }
    val visits by source.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var filterText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var clear by remember { mutableStateOf(false) }
    LazyColumn {
        if (visits.isEmpty()) item { Text("Здесь появятся прочитанные темы", Modifier.padding(20.dp)) }
        if (visits.isNotEmpty()) item {
            var menu by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SearchField("Поиск в истории · " + visits.size, filterText) { filterText = it }
                }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(painterResource(R.drawable.ic_more_vert), "Управление историей")
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Очистить историю") }, onClick = { menu = false; clear = true })
                    }
                }
            }
        }
        val filtered = visits.filter { it.title.contains(filterText.trim(), ignoreCase = true) }
        if (filtered.isEmpty() && visits.isNotEmpty()) item { Text("Совпадений нет", Modifier.padding(16.dp)) }
        items(filtered, key = { it.topic }) { visit ->
            val link = PageKey(PageKind.Topic, visit.url)
            val date = visitDate(visit.openedAt)
            EntryRow(Entry(link, visit.title, metadata = date)) { open(link) }
        }
    }
    if (clear) AlertDialog(
        onDismissRequest = { clear = false },
        title = { Text("Очистить историю форума?") },
        confirmButton = {
            TextButton(onClick = { clear = false; scope.launch { history.clear(owner) } }) { Text("Очистить") }
        },
        dismissButton = { TextButton(onClick = { clear = false }) { Text("Отмена") } },
    )
}

@Composable
internal fun visitDate(time: Long): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    val date = java.util.Date(time)
    return java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.forLanguageTag("ru")).format(date) +
        " · " + android.text.format.DateFormat.getTimeFormat(context).format(date)
}

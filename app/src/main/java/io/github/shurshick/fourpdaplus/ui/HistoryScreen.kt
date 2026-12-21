package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.padding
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
internal fun HistoryScreen(history: TopicHistory, owner: String, open: (PageKey) -> Unit) {
    val source = remember(history, owner) { history.observe(owner) }
    val visits by source.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var clear by remember { mutableStateOf(false) }
    LazyColumn {

        if (visits.isEmpty()) item { Text("Здесь появятся прочитанные темы", Modifier.padding(20.dp)) }
        if (visits.isNotEmpty()) item {
            TextButton(onClick = { clear = true }, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Очистить историю") }
        }
        items(visits, key = { it.topic }) { visit ->
            val link = PageKey(PageKind.Topic, visit.url)
            val date = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                .format(java.util.Date(visit.openedAt))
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

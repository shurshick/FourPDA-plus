package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.shurshick.fourpdaplus.data.ModerationForm
import io.github.shurshick.fourpdaplus.data.moderationUrl
import kotlinx.coroutines.launch

@Composable
internal fun ModerationDialog(topic: String, model: PageViewModel, close: () -> Unit) {
    var count by remember { mutableIntStateOf(500) }
    var rating by remember { mutableIntStateOf(0) }
    var url by remember(count, rating) { mutableStateOf(moderationUrl(topic, count, rating)) }
    var form by remember(url) { mutableStateOf<ModerationForm?>(null) }
    var loading by remember(url) { mutableStateOf(true) }
    var selected by remember(url) { mutableStateOf(emptySet<String>()) }
    var move by remember(url) { mutableStateOf(true) }
    var destination by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(url) {
        form = model.moderation(topic, url)
        move = form?.actions?.contains("mov") == true
        loading = false
    }
    val panel = form
    val summary = if (move) "Перенести в тему №$destination" else "Удалить из темы №$topic"
    AlertDialog(
        onDismissRequest = { if (!busy) { if (confirm) confirm = false else close() } },
        title = { Text(if (confirm) "$summary?" else "Куратор темы", style = MaterialTheme.typography.titleLarge) },
        text = {
            when {
                busy || loading -> LinearProgressIndicator()
                feedback != null -> Text(feedback.orEmpty())
                panel == null -> Column {
                    Text("4PDA не вернул форму куратора. Проверьте права в этой теме, фильтр и соединение.")
                    if (url != moderationUrl(topic, 500, 0)) TextButton(onClick = {
                        count = 500
                        rating = 0
                        url = moderationUrl(topic, count, rating)
                    }) { Text("Сбросить фильтры") }
                }
                confirm -> LazyColumn {
                    item { Text("Выбрано сообщений: " + selected.size + ". Отменить действие в клиенте нельзя.") }
                    items(panel.posts.filter { it.id in selected }) { Text("#" + it.id + " · " + it.author) }
                }
                else -> Column {
                    Row {
                        Choice("Постов", listOf("100","500","1000","5000","Все"), listOf(100,500,1000,5000,0).indexOf(count)) {
                            count = listOf(100,500,1000,5000,0)[it]
                        }
                        Choice("Рейтинг", listOf("любой","< 0","< −1","< −2","< −5"), rating) { rating = it }
                    }
                    if (panel.pages.isNotEmpty()) LazyRow {
                        items(panel.pages) { (name, page) -> TextButton(onClick = { url = page }) { Text(name) } }
                    }
                    val ids = remember(panel) { panel.posts.map { it.id }.toSet() }
                    Row {
                        TextButton(onClick = { selected = if (ids == selected) emptySet() else ids }) {
                            Text(if (ids == selected) "Снять все" else "Все")
                        }
                        TextButton(onClick = { selected = ids - selected }) { Text("Инверсия") }
                        Text("Выбрано " + selected.size, Modifier.padding(top = 14.dp), style = MaterialTheme.typography.labelSmall)
                    }
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        items(panel.posts, key = { it.id }) { post ->
                            val checked = post.id in selected
                            Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) {
                                selected = if (it) selected + post.id else selected - post.id
                            }.padding(vertical = 8.dp)) {
                                Checkbox(checked, null)
                                Column(Modifier.padding(start = 8.dp)) {
                                    Text(post.author + " · #" + post.id, style = MaterialTheme.typography.labelLarge)
                                    Text(post.excerpt, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                    Row {
                        if ("mov" in panel.actions) FilterChip(move, { move = true }, { Text("Перенос") })
                        Spacer(Modifier.width(6.dp))
                        if ("del" in panel.actions) FilterChip(!move, { move = false }, { Text("Удаление") })
                    }
                    if (move) OutlinedTextField(destination, { destination = it.filter(Char::isDigit).take(18) },
                        singleLine = true, shape = androidx.compose.material3.MaterialTheme.shapes.medium, colors = formColors(), label = { Text("Номер темы") })
                }
            }
        },
        confirmButton = {
            if (panel != null && feedback == null && !busy) {
                val valid = if (move) "mov" in panel.actions && destination != topic &&
                    destination.matches(Regex("[1-9][0-9]{0,17}")) else "del" in panel.actions
                TextButton(enabled = selected.isNotEmpty() && valid, onClick = {
                    if (!confirm) confirm = true else {
                        busy = true
                        scope.launch {
                            val sent = model.moderate(panel, selected, destination.takeIf { move })
                            feedback = if (sent) "Запрос отправлен. Проверьте изменения в теме."
                                else "Действие не подтверждено. Проверьте тему перед повтором."
                            confirm = false
                            busy = false
                        }
                    }
                }) { Text(if (!confirm) "Далее" else if (move) "Перенести" else "Удалить",
                    color = if (confirm && !move) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified) }
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { if (confirm) confirm = false else close() }) {
            Text(if (confirm) "Отмена" else "Закрыть")
        } },
    )
}

@Composable
private fun Choice(label: String, options: List<String>, index: Int, choose: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text(label + " · " + options[index]) }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEachIndexed { id, option ->
                DropdownMenuItem(text = { Text(option) }, onClick = { expanded = false; choose(id) })
            }
        }
    }
}

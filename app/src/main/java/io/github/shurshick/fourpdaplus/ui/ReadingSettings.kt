package io.github.shurshick.fourpdaplus.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.*
import io.github.shurshick.fourpdaplus.preferences
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException

internal data class Reading(
    val zoom: Int = 100,
    val avatars: Boolean = true,
    val images: Boolean = true,
    val compactNews: Boolean = true,
    val keepAwake: Boolean = false,
    val volumeScroll: Boolean = false,
    val chatInterval: Int = 15,
    val showRecent: Boolean = true,
    val start: Section = Section.News,
)

internal val LocalReading = staticCompositionLocalOf { Reading() }
private val zoom = intPreferencesKey("reading.zoom")
private val avatars = booleanPreferencesKey("reading.avatars")
private val images = booleanPreferencesKey("reading.images")
private val compact = booleanPreferencesKey("news.compact")
internal val chatInterval = intPreferencesKey("qms.interval")
private val volume = booleanPreferencesKey("reading.volumeScroll")
private val recent = booleanPreferencesKey("home.recent")
private val startSection = stringPreferencesKey("home.section")
private val awake = booleanPreferencesKey("reading.keepAwake")

internal fun android.content.Context.readingSettings() = preferences.data.map {
    Reading((it[zoom] ?: 100).coerceIn(80, 160), it[avatars] ?: true, it[images] ?: true,
        it[compact] ?: true, it[awake] ?: false, it[volume] ?: false,
        it[chatInterval]?.takeIf { value -> value in listOf(0, 15, 30, 60) } ?: 15, it[recent] ?: true,
        Section.entries.firstOrNull { section -> section.name == it[startSection] } ?: Section.News)
}.catch { if (it is IOException) emit(Reading()) else throw it }

@Composable
internal fun ReadingSettings() {
    val context = LocalContext.current
    val current = LocalReading.current
    val scope = rememberCoroutineScope()
    fun change(update: (MutablePreferences) -> Unit) {
        scope.launch {
            try {
                context.preferences.edit { update(it) }
            } catch (_: IOException) {
                Toast.makeText(context, "Не удалось сохранить настройку", Toast.LENGTH_SHORT).show()
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Размер текста · "+current.zoom+"%", style = MaterialTheme.typography.titleMedium)
                Text("Темы, статьи, характеристики и QMS", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = current.zoom > 80, onClick = {
                        change { it[zoom] = ((it[zoom] ?: 100) - 10).coerceAtLeast(80) }
                    }) { Text("А−") }
                    Text("Пример текста", Modifier.weight(1f), fontSize = (current.zoom * .16f).sp)
                    TextButton(enabled = current.zoom < 160, onClick = {
                        change { it[zoom] = ((it[zoom] ?: 100) + 10).coerceAtMost(160) }
                    }) { Text("А+") }
                }
            }
        }
        item {
            var choose by remember { mutableStateOf(false) }
            TextButton(onClick = { choose = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("При запуске · " + current.start.title)
            }
            if (choose) AlertDialog(
                onDismissRequest = { choose = false }, title = { Text("При запуске") },
                text = { Column {
                    Section.entries.forEach { section ->
                        TextButton(onClick = { change { it[startSection] = section.name }; choose = false }) {
                            RadioButton(selected = section == current.start, onClick = null)
                            Text(section.title, Modifier.padding(start = 10.dp))
                        }
                    }
                } }, confirmButton = { TextButton(onClick = { choose = false }) { Text("Закрыть") } },
            )
        }
        item { Option("Недавние темы на главной", current.showRecent) { value -> change { it[recent] = value } } }
        item { Option("Компактные новости", current.compactNews) { value -> change { it[compact] = value } } }
        item { Option("Аватары в темах", current.avatars) { value -> change { it[avatars] = value } } }
        item { Option("Изображения в ленте, DevDB и при чтении", current.images) { value -> change { it[images] = value } } }
        item { Option("Листать темы и статьи кнопками громкости", current.volumeScroll) { value ->
            change { it[volume] = value }
        } }
        item { Option("Не гасить экран при чтении", current.keepAwake) { value -> change { it[awake] = value } } }
        item { TextButton(modifier = Modifier.padding(horizontal = 8.dp), onClick = {
            change { it.remove(zoom); it.remove(avatars); it.remove(images); it.remove(compact); it.remove(awake); it.remove(volume); it.remove(recent); it.remove(startSection) }
        }) { Text("Сбросить настройки чтения") } }
    }
}

@Composable
private fun Option(label: String, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch, onValueChange = change)
        .padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = enabled, onCheckedChange = null)
    }
}

@Composable
internal fun ChatIntervalDialog(close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val current = LocalReading.current.chatInterval
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Обновление QMS") },
        text = {
            Column {
                Text("Только пока диалог открыт на экране", style = MaterialTheme.typography.bodyMedium)
                for (seconds in listOf(0, 15, 30, 60)) {
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                context.preferences.edit { it[chatInterval] = seconds }
                                close()
                            } catch (_: IOException) {
                                Toast.makeText(context, "Не удалось сохранить интервал", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }) {
                        RadioButton(selected = current == seconds, onClick = null)
                        Text(if (seconds == 0) "Вручную" else "Каждые $seconds с", Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Закрыть") } },
    )
}

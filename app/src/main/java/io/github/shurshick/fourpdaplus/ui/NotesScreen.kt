package io.github.shurshick.fourpdaplus.ui

import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.LocalNote
import io.github.shurshick.fourpdaplus.data.NotesBackup
import io.github.shurshick.fourpdaplus.data.NotesDao
import io.github.shurshick.fourpdaplus.data.NotesFileException
import io.github.shurshick.fourpdaplus.data.NotesFileProblem
import io.github.shurshick.fourpdaplus.data.NotesServerException
import io.github.shurshick.fourpdaplus.data.RemoteNotes
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.Site
import io.github.shurshick.fourpdaplus.data.missingNotes
import io.github.shurshick.fourpdaplus.data.noteDate
import io.github.shurshick.fourpdaplus.data.noteId
import io.github.shurshick.fourpdaplus.data.topicNote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

internal data class ImportNotesPreview(val notes: List<LocalNote>, val additions: List<LocalNote>)

internal data class NotesOperations(
    val busy: Boolean = false,
    val preview: ImportNotesPreview? = null,
    val message: String? = null,
    val error: Boolean = false,
)

internal class NotesModel(
    private val notes: NotesDao,
    private val backup: NotesBackup,
    private val remote: RemoteNotes,
    val topic: String?,
    val topicTitle: String,
) : ViewModel() {
    val query = MutableStateFlow("")
    val operations = MutableStateFlow(NotesOperations())
    val serverHost = MutableStateFlow<String?>(null)

    init { viewModelScope.launch { serverHost.value = remote.host() } }
    val visible = notes.observe(topic).combine(query) { rows, term ->
        val search = term.trim()
        if (search.isEmpty()) rows else rows.filter {
            it.title.contains(search, true) || it.body.contains(search, true) ||
                it.topic.contains(search, true) || it.user.contains(search, true)
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun connectServer(url: String) = runOperation("Не удалось подключиться к серверу заметок") {
        serverHost.value = remote.connect(url)
        NotesOperations(message = "Сервер подключён. Запусти синхронизацию из меню заметок")
    }

    fun disconnectServer() = runOperation("Не удалось отключить сервер заметок") {
        remote.disconnect()
        serverHost.value = null
        NotesOperations(message = "Сервер отключён. Заметки сохранены на устройстве")
    }

    fun sync() = runOperation("Не удалось завершить синхронизацию. Повтори после проверки сети") {
        val result = remote.sync()
        val report = "Получено — ${result.downloaded}, отправлено — ${result.uploaded}, удалено на сервере — ${result.deleted}."
        when {
            result.pending -> NotesOperations(
                message = "$report Сервер не подтвердил запись. Следующая синхронизация проверит её без повторной отправки.",
                error = true,
            )
            result.conflicts > 0 -> NotesOperations(
                message = "$report Конфликтов — ${result.conflicts}. Обе версии сохранены.",
                error = true,
            )
            else -> NotesOperations(message = report)
        }
    }

    fun previewImport(uri: Uri) = runOperation("Не удалось открыть резервную копию") {
        val entries = backup.read(uri)
        NotesOperations(preview = ImportNotesPreview(entries, missingNotes(notes.all(), entries)))
    }

    fun closePreview() { operations.update { it.copy(preview = null) } }

    fun confirmImport() {
        val entries = operations.value.preview?.notes ?: return
        runOperation("Не удалось импортировать заметки") {
            val count = notes.merge(entries)
            NotesOperations(message = if (count == 0) "Все заметки из копии уже есть" else "Добавлено заметок: $count")
        }
    }

    fun export(uri: Uri) = runOperation("Не удалось сохранить резервную копию") {
        val entries = notes.all()
        backup.save(uri, entries)
        NotesOperations(message = "Резервная копия сохранена")
    }

    fun delete(note: LocalNote) = runOperation("Не удалось удалить заметку") {
        notes.delete(note.id)
        NotesOperations(message = "Заметка удалена")
    }

    private fun runOperation(failure: String, action: suspend () -> NotesOperations) {
        if (operations.value.busy) return
        operations.value = NotesOperations(busy = true)
        viewModelScope.launch {
            operations.value = try {
                action()
            } catch (error: NotesFileException) {
                NotesOperations(message = when (error.problem) {
                    NotesFileProblem.Invalid -> "Выбери копию заметок ForPDA в формате SQLite"
                    NotesFileProblem.TooLarge -> "Копия превышает 16 МБ или 10 000 заметок"
                }, error = true)
            } catch (error: NotesServerException) {
                NotesOperations(message = error.message ?: failure, error = true)
            } catch (_: IOException) {
                NotesOperations(message = failure, error = true)
            } catch (_: SQLiteException) {
                NotesOperations(message = failure, error = true)
            } catch (_: SecurityException) {
                NotesOperations(message = "Нет доступа к выбранному файлу", error = true)
            }
        }
    }
}

@Composable
internal fun NotesScreen(
    model: NotesModel,
    dao: NotesDao,
    navigate: (PageKey) -> Unit,
    openExternal: (String) -> Unit,
) {
    val rows by model.visible.collectAsStateWithLifecycle()
    val query by model.query.collectAsStateWithLifecycle()
    val operations by model.operations.collectAsStateWithLifecycle()
    val host by model.serverHost.collectAsStateWithLifecycle()
    var serverSettings by remember { mutableStateOf(false) }
    val editor = viewModel<NoteEditorModel>()
    var delete by remember { mutableStateOf<LocalNote?>(null) }
    var actions by rememberSaveable { mutableStateOf(false) }
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::previewImport) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        it?.let(model::export)
    }

    LazyColumn(Modifier.imePadding()) {
        item {
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 9.dp)) {
                androidx.compose.material3.FilledTonalButton(shape = MaterialTheme.shapes.medium, onClick = {
                    editor.open(model.topic?.let { id -> topicNote(id, model.topicTitle) } ?: LocalNote())
                },
                    enabled = !operations.busy) { Text("Добавить заметку") }
                if (model.topic == null) Box {
                    IconButton(onClick = { actions = true }, enabled = !operations.busy) {
                        Icon(painterResource(R.drawable.ic_more_vert), "Действия с заметками")
                    }
                    DropdownMenu(actions, onDismissRequest = { actions = false }) {
                        if (host != null) DropdownMenuItem(text = { Text("Синхронизировать") }, onClick = {
                            actions = false
                            model.sync()
                        })
                        DropdownMenuItem(text = { Text("Сервер заметок") }, onClick = {
                            actions = false
                            serverSettings = true
                        })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Импортировать SQLite") }, onClick = {
                            actions = false
                            pickBackup.launch(arrayOf("*/*"))
                        })
                        DropdownMenuItem(text = { Text("Сохранить копию SQLite") }, onClick = {
                            actions = false
                            export.launch("fourpda_notes.sqlite")
                        })
                    }
                }
            }
        }
        if (model.topicTitle.isNotBlank()) item {
            Text(model.topicTitle, Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        if (rows == null || operations.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        operations.message?.let { message ->
            item {
                Text(message, Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    color = if (operations.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        }
        if (rows.orEmpty().isNotEmpty() || query.isNotEmpty()) item {
            SearchField("Поиск по заметкам", query, limit = Int.MAX_VALUE) { model.query.value = it }
        }
        if (rows?.isEmpty() == true && !operations.busy) item {
            Text(if (query.isBlank()) "Заметок пока нет" else "Совпадений нет", Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(rows.orEmpty(), key = LocalNote::id) { note ->
            NoteRow(note, { editor.open(note) }, { delete = note }, navigate, openExternal)
        }
    }

    if (serverSettings) NotesServerDialog(host, close = { serverSettings = false }, connect = {
        serverSettings = false
        model.connectServer(it)
    }, disconnect = {
        serverSettings = false
        model.disconnectServer()
    })

    NoteEditorDialog(editor, dao)
    delete?.let { note ->
        AlertDialog(
            onDismissRequest = { delete = null }, title = { Text("Удалить заметку?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(note.label, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (host != null) Text("Если заметка уже была отправлена, она также удалится с сервера при синхронизации.")
                }
            },
            confirmButton = { TextButton(onClick = { delete = null; model.delete(note) }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { delete = null }) { Text("Отмена") } },
        )
    }
    operations.preview?.let { preview ->
        AlertDialog(
            onDismissRequest = model::closePreview,
            title = { Text("Импорт заметок") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Записей в копии — ${preview.notes.size}. Добавится — ${preview.additions.size}.")
                    preview.additions.take(4).forEach { Text(it.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            },
            confirmButton = {
                TextButton(onClick = model::confirmImport, enabled = preview.additions.isNotEmpty()) { Text("Импортировать") }
            },
            dismissButton = { TextButton(onClick = model::closePreview) { Text("Закрыть") } },
        )
    }
}

@Composable
private fun NotesServerDialog(
    host: String?,
    close: () -> Unit,
    connect: (String) -> Unit,
    disconnect: () -> Unit,
) {
    val url = remember { TextFieldState() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Сервер заметок") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (host != null) Text("Подключён $host")
                Text("Вставь HTTPS-ссылку на notes.php с параметром password из настроек ForPDA.")
                Text("Синхронизация отправит на сервер локальные заметки и их изменения.")
                OutlinedSecureTextField(
                    url, Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium, colors = formColors(), label = { Text("Адрес сервера") },
                    textObfuscationMode = TextObfuscationMode.Hidden,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { connect(url.text.toString()) }, enabled = url.text.isNotBlank()) {
                Text(if (host == null) "Подключить" else "Заменить")
            }
        },
        dismissButton = {
            if (host != null) TextButton(onClick = disconnect) { Text("Отключить") }
            TextButton(onClick = close) { Text("Закрыть") }
        },
    )
}

@Composable
private fun NoteRow(
    note: LocalNote,
    edit: () -> Unit,
    remove: () -> Unit,
    navigate: (PageKey) -> Unit,
    openExternal: (String) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val post = note.postPage()
    val topic = note.topicPage()
    val metadata = listOf(note.topic.takeUnless { it == note.label }.orEmpty(), note.date)
        .filter(String::isNotBlank).joinToString(" · ")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f).clickable(role = Role.Button, onClick = edit).padding(horizontal = 16.dp, vertical = 10.dp)) {
            if (metadata.isNotBlank()) Text(metadata, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(note.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note.body.isNotBlank()) Text(note.body.take(420), style = MaterialTheme.typography.bodyMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.padding(end = 2.dp)) {
            TopicOverflow(false, menu, { menu = it }, description = "Меню заметки") {
                DropdownMenuItem(text = { Text("Редактировать") }, onClick = { menu = false; edit() })
                post?.let { page ->
                    DropdownMenuItem(text = { Text("Открыть сообщение") }, onClick = { menu = false; navigate(page) })
                }
                topic?.let { page ->
                    DropdownMenuItem(text = { Text("Открыть тему") }, onClick = { menu = false; navigate(page) })
                }
                if (noteId(note.userId)) DropdownMenuItem(text = { Text(note.user.ifBlank { "Профиль автора" }) },
                    onClick = { menu = false; navigate(Site.profile(note.userId)) })
                note.safeSource()?.let { source ->
                    val page = Site.link(Site.HOME, source)?.let(Site::destination)
                    if (page == null || (page != post && page != topic)) DropdownMenuItem(
                        text = { Text("Открыть источник") }, onClick = {
                            menu = false
                            if (page == null) openExternal(source) else navigate(page)
                        },
                    )
                }
                DropdownMenuItem(text = { Text("Удалить") }, onClick = { menu = false; remove() })
            }
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}


internal class NoteEditorModel : ViewModel() {
    var seed by mutableStateOf<LocalNote?>(null)
        private set
    var title by mutableStateOf("")
    var body by mutableStateOf("")
    var saving by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    fun open(note: LocalNote?) {
        if (saving) return
        seed = note
        title = note?.title.orEmpty()
        body = note?.body.orEmpty()
        error = null
    }

    fun save(dao: NotesDao, onSaved: () -> Unit) {
        val initial = seed ?: return
        if (saving || title.isBlank() && body.isBlank()) return
        saving = true
        val note = initial.copy(title = title, body = body, date = if (initial.id == 0L) noteDate() else initial.date)
        viewModelScope.launch {
            try {
                val saved = if (note.id == 0L) dao.insert(note) > 0 else dao.update(note) == 1
                if (saved) {
                    saving = false
                    open(null)
                    onSaved()
                } else error = "Заметка уже удалена"
            } catch (_: SQLiteException) {
                error = "Не удалось сохранить заметку"
            } finally { saving = false }
        }
    }
}

@Composable
internal fun NoteEditorDialog(editor: NoteEditorModel, dao: NotesDao, onSaved: () -> Unit = {}) = with(editor) {
    val seed = editor.seed ?: return@with
    val onClose = { open(null) }
    var confirmClose by remember(seed) { mutableStateOf(false) }
    val requestClose = {
        if (!saving) {
            if (title != seed.title || body != seed.body) confirmClose = true else onClose()
        }
    }
    WritingScreen(requestClose) {
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = requestClose, enabled = !saving) {
                Icon(painterResource(R.drawable.ic_back), "Отмена", tint = MaterialTheme.colorScheme.onSurface)
            }
            Text(if (seed.id == 0L) "Новая заметка" else "Заметка", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
            androidx.compose.material3.FilledTonalButton(shape = MaterialTheme.shapes.medium,
                colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                    disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .09f),
                    disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .78f),
                ), onClick = {
                save(dao, onSaved)
            }, enabled = !saving && (title.isNotBlank() || body.isNotBlank())) { Text("Сохранить") }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (seed.topicId.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (seed.postId.isBlank()) seed.topic.ifBlank { "Заметка к теме" }
                    else seed.topic.ifBlank { "Заметка к сообщению" } + " · Сообщение", style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            OutlinedTextField(title, { title = it; error = null }, Modifier.fillMaxWidth(), enabled = !saving,
                shape = MaterialTheme.shapes.medium, colors = formColors(), label = { Text("Заголовок заметки") }, singleLine = true)
            OutlinedTextField(body, { body = it; error = null }, Modifier.fillMaxWidth().weight(1f), enabled = !saving,
                shape = MaterialTheme.shapes.medium, colors = formColors(), label = { Text("Текст заметки") })
        }
        if (confirmClose) {
            AlertDialog(
                onDismissRequest = { confirmClose = false },
                title = { Text("Закрыть без сохранения?") },
                confirmButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
                dismissButton = { TextButton(onClick = { confirmClose = false }) { Text("Продолжить") } },
            )
        }
    }
}

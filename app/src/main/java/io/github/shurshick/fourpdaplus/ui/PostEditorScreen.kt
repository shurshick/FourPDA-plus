package io.github.shurshick.fourpdaplus.ui

import android.database.sqlite.SQLiteException

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.shurshick.fourpdaplus.data.ComposerTarget
import io.github.shurshick.fourpdaplus.data.FavoritesFailure
import io.github.shurshick.fourpdaplus.data.ForumAccount
import io.github.shurshick.fourpdaplus.data.Page
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.PageKind
import io.github.shurshick.fourpdaplus.data.PostComposer
import io.github.shurshick.fourpdaplus.data.PostDraft
import io.github.shurshick.fourpdaplus.data.PostDrafts
import io.github.shurshick.fourpdaplus.data.PostFile
import io.github.shurshick.fourpdaplus.data.PostForm
import io.github.shurshick.fourpdaplus.data.PostMode
import io.github.shurshick.fourpdaplus.data.bbCodePreview
import io.github.shurshick.fourpdaplus.data.forumHome
import io.github.shurshick.fourpdaplus.data.postBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class EditorState(
    val form: PostForm? = null,
    val text: TextFieldValue = TextFieldValue(),
    val title: String = "",
    val reason: String = "",
    val signature: Boolean = false,
    val emoticons: Boolean = false,
    val file: PostFile? = null,
    val loading: Boolean = true,
    val sending: Boolean = false,
    val message: String? = null,
    val posted: PageKey? = null,
)

internal class EditorModel(
    val target: ComposerTarget,
    private val account: ForumAccount,
    private val api: PostComposer,
    private val drafts: PostDrafts,
    private val resolver: ContentResolver,
) : ViewModel() {
    private val mutable = MutableStateFlow(EditorState())
    val state = mutable.asStateFlow()
    private val writes = Mutex()

    init { load() }

    fun load() {
        mutable.update { it.copy(loading = true, message = null) }
        viewModelScope.launch {
            try {
                val form = api.load(target)
                val saved = try { drafts.get(account.id, target.draftKey) } catch (_: SQLiteException) { null }
                mutable.value = EditorState(
                    form = form, text = TextFieldValue(saved?.body ?: form.text), title = saved?.title ?: form.title,
                    reason = saved?.reason ?: form.reason, signature = form.signature == true,
                    emoticons = form.emoticons == true, loading = false,
                )
            } catch (_: FavoritesFailure) {
                mutable.update { it.copy(loading = false, message = "4PDA не открыл форму. Проверь вход и права на форуме.") }
            }
        }
    }

    fun text(value: TextFieldValue) {
        val old = mutable.value.text
        mutable.update { it.copy(text = value, message = null) }
        if (value.text != old.text) persist()
    }

    fun title(value: String) { mutable.update { it.copy(title = value) }; persist() }
    fun reason(value: String) { mutable.update { it.copy(reason = value) }; persist() }
    fun toggleSignature() = mutable.update { it.copy(signature = !it.signature) }
    fun toggleEmoticons() = mutable.update { it.copy(emoticons = !it.emoticons) }
    fun selectFile(uri: Uri?) {
        if (uri == null) {
            mutable.update { it.copy(file = null) }
            return
        }
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                try {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                        ?.use { row ->
                            if (!row.moveToFirst()) null else PostFile(uri, row.getString(0) ?: "Вложение",
                                resolver.getType(uri) ?: "application/octet-stream",
                                if (row.isNull(1)) null else row.getLong(1))
                        }
                } catch (_: SecurityException) { null }
            }
            mutable.update { if (file == null) it.copy(message = "Не удалось открыть выбранный файл") else it.copy(file = file) }
        }
    }

    fun format(tag: String) {
        val value = state.value.text
        val start = value.selection.min
        val end = value.selection.max
        val open = "[$tag]"
        val content = value.text.substring(start, end)
        val next = value.text.replaceRange(start, end, "$open$content[/$tag]")
        text(TextFieldValue(next, TextRange(start + open.length, end + open.length)))
    }

    fun saveAndLeave(leave: () -> Unit) {
        viewModelScope.launch {
            if (!writes.withLock { save(mutable.value) }) return@launch
            leave()
        }
    }

    fun send() {
        val old = state.value
        val form = old.form ?: return
        if (old.sending || old.text.text.isBlank()) return
        if (account.cookies.memberId() != account.id) {
            mutable.update { it.copy(message = "Сессия 4PDA завершилась. Войди снова.") }
            return
        }
        mutable.value = old.copy(sending = true, message = null)
        viewModelScope.launch {
            try {
                if (!writes.withLock { save(old) }) return@launch
                val body = postBody(form, old.text.text, old.title, old.reason, old.signature, old.emoticons, resolver, old.file)
                val destination = api.submit(target, form, body)
                try { writes.withLock { drafts.remove(account.id, target.draftKey) } } catch (_: SQLiteException) { }
                mutable.update { it.copy(posted = destination, sending = false) }
            } catch (_: FavoritesFailure) {
                mutable.update { it.copy(sending = false,
                    message = "4PDA не подтвердил отправку. Перед повтором проверь тему. Черновик сохранён.") }
            } catch (_: IllegalArgumentException) {
                mutable.update { it.copy(sending = false, message = "В сообщении есть символы, которые форма 4PDA не принимает.") }
            }
        }
    }

    private fun persist() {
        viewModelScope.launch { writes.withLock { if (!state.value.sending && state.value.posted == null) save(state.value) } }
    }

    private suspend fun save(state: EditorState): Boolean = try {
        if (state.form != null) drafts.put(PostDraft(account.id, target.draftKey, state.text.text, state.title, state.reason))
        true
    } catch (_: SQLiteException) {
        mutable.update { it.copy(message = "Не удалось сохранить черновик", sending = false) }
        false
    }
}

@Composable
internal fun PostEditorScreen(model: EditorModel, back: () -> Unit, posted: (PageKey) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    var preview by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), model::selectFile)
    BackHandler { if (!state.sending) model.saveAndLeave(back) }
    LaunchedEffect(state.posted) { state.posted?.let(posted) }
    val form = state.form
    val title = when (model.target.mode) {
        PostMode.Reply, PostMode.Quote -> "Ответ в теме"
        PostMode.Edit -> "Редактировать сообщение"
        PostMode.NewTopic -> "Новая тема"
    }
    if (preview && form != null) {
        Column {
            TextButton(onClick = { preview = false }) { Text("Вернуться к редактору") }
            Reader(Page.Reader("Предпросмотр", bbCodePreview(state.text.text)), PageKey(PageKind.Topic, forumHome.toString()),
                {}, Modifier.weight(1f).fillMaxWidth(), {})
        }
    } else {
        LazyColumn(Modifier.imePadding()) {
            item { Title(title) }
            if (state.loading || state.sending) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            state.message?.let { error ->
                item { Text(error, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error) }
            }
            if (!state.loading && form == null) item {
                TextButton(onClick = model::load, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Повторить") }
            }
            if (form != null) item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (form.titleField != null) OutlinedTextField(state.title, model::title, Modifier.fillMaxWidth(),
                        enabled = !state.sending, label = { Text("Название темы") }, singleLine = true)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(enabled = !state.sending, onClick = { model.format("b") }) { Text("Жирный") }
                        TextButton(enabled = !state.sending, onClick = { model.format("i") }) { Text("Курсив") }
                        var formatting by remember { mutableStateOf(false) }
                        Box {
                            TextButton(enabled = !state.sending, onClick = { formatting = true }) { Text("BBCode") }
                            DropdownMenu(formatting, onDismissRequest = { formatting = false }) {
                                listOf("u" to "Подчеркнуть", "quote" to "Цитата", "spoiler" to "Спойлер",
                                    "code" to "Код", "url" to "Ссылка", "img" to "Картинка").forEach { (tag, label) ->
                                    DropdownMenuItem(text = { Text(label) }, onClick = { formatting = false; model.format(tag) })
                                }
                            }
                        }
                    }
                    OutlinedTextField(state.text, model::text, Modifier.fillMaxWidth().heightIn(min = 160.dp),
                        enabled = !state.sending, label = { Text("Сообщение") })
                    if (form.reasonField != null) OutlinedTextField(state.reason, model::reason, Modifier.fillMaxWidth(),
                        enabled = !state.sending, label = { Text("Причина правки") })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (form.signature != null) FilterChip(state.signature, model::toggleSignature, { Text("Подпись") }, enabled = !state.sending)
                        if (form.emoticons != null) FilterChip(state.emoticons, model::toggleEmoticons, { Text("Смайлы") }, enabled = !state.sending)
                        if (form.fileField != null) TextButton(enabled = !state.sending, onClick = { picker.launch(arrayOf("*/*")) }) { Text("Прикрепить файл") }
                    }
                    state.file?.let { file ->
                        Text(file.name)
                        TextButton(enabled = !state.sending, onClick = { model.selectFile(null) }) { Text("Убрать файл") }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !state.sending && state.text.text.isNotBlank() &&
                            (form.titleField == null || state.title.isNotBlank()), onClick = { confirm = true }) { Text("Отправить") }
                        TextButton(enabled = !state.sending, onClick = { preview = true }) { Text("Предпросмотр") }
                        TextButton(enabled = !state.sending, onClick = { model.saveAndLeave(back) }) { Text("Сохранить черновик") }
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Отправить сообщение на 4PDA?") },
        confirmButton = { TextButton(onClick = { confirm = false; model.send() }) { Text("Отправить") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } },
    )
}

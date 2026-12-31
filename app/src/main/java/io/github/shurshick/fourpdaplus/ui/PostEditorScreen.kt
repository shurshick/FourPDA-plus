package io.github.shurshick.fourpdaplus.ui

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.Page
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.PageKind
import io.github.shurshick.fourpdaplus.data.PostMode
import io.github.shurshick.fourpdaplus.data.bbCodePreview
import io.github.shurshick.fourpdaplus.data.forumHome

@Composable
internal fun PostEditorScreen(model: EditorModel, back: () -> Unit, expand: (() -> Unit)? = null, topicTitle: String? = null, posted: (PageKey) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    var preview by rememberSaveable { mutableStateOf(false) }
    val confirmPost = LocalReading.current.confirmPost
    var confirm by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    if (state.filePanel) CurrentFilesDialog(model, state)
    val keyboard = LocalSoftwareKeyboardController.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), model::selectFiles)
    val goBack = {
        if (preview) preview = false
        else if (!state.busy) model.saveAndLeave(back)
    }
    BackHandler(onBack = goBack)
    LaunchedEffect(state.posted) { state.posted?.let(posted) }

    val heading = when (model.target.mode) {
        PostMode.Reply, PostMode.Quote -> "Ответ в теме"
        PostMode.Edit -> "Правка сообщения"
        PostMode.NewTopic -> "Новая тема"
    }
    val allowFiles = state.form?.fileField != null || state.restored && state.form == null
    val changedForm = state.rejectedFiles
    Column(Modifier.fillMaxSize().imePadding()) {
        ReaderBar(if (preview) "Предпросмотр" else if (expand != null) "Быстрый ответ" else heading, goBack,
            model.target.nick?.takeIf { it.isNotBlank() } ?: topicTitle ?: model.target.topic?.let { "Тема №$it" }) {
            if (expand != null) IconButton(onClick = expand) { Icon(painterResource(R.drawable.ic_expand), "Развернуть редактор") }
            if (preview) {
                TextButton(onClick = { preview = false }) { Text("Редактор", color = MaterialTheme.colorScheme.onSurface) }
            } else {
                IconButton(
                    onClick = { keyboard?.hide(); preview = true },
                    enabled = state.editable && !state.busy && model.body.text.isNotBlank(),
                    modifier = Modifier.semantics { contentDescription = "Предпросмотр" },
                ) { Icon(painterResource(R.drawable.ic_preview), null) }
                IconButton(
                    onClick = { keyboard?.hide(); if (confirmPost) confirm = true else model.send() },
                    enabled = model.canSend(state),
                    modifier = Modifier.semantics { contentDescription = "Отправить" },
                ) { Icon(painterResource(R.drawable.ic_send), null) }
                Box {
                    TopicOverflow(false, menu, { menu = it }, enabled = state.editable && !state.busy,
                        description = "Меню редактора") {
                        if (model.target.mode == PostMode.Edit && state.form != null) {
                            MenuAction("Файлы сообщения", { menu = false }) { model.loadFiles() }
                        }
                        MenuAction("Сохранить черновик", { menu = false }) { model.saveAndLeave(back) }
                        state.signature?.let { checked ->
                            DropdownMenuItem(text = { Text("Подпись") }, onClick = model::toggleSignature,
                                leadingIcon = { Checkbox(checked, onCheckedChange = null) })
                        }
                        state.emoticons?.let { checked ->
                            DropdownMenuItem(text = { Text("Смайлы") }, onClick = model::toggleEmoticons,
                                leadingIcon = { Checkbox(checked, onCheckedChange = null) })
                        }
                    }
                }
            }
        }
        if (state.loading || state.readingFile || state.sending) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.progress?.let { Text(it, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelMedium) }
        state.message?.let { notice ->
            Text(notice, Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (!state.loading && state.form == null && !preview) {
            TextButton(onClick = model::load, modifier = Modifier.padding(horizontal = 6.dp)) { Text("Повторить загрузку формы") }
        }

        if (preview) {
            val text = model.body.text.toString()
            val html = remember(text) { bbCodePreview(text) }
            Reader(Page.Reader(heading, html), PageKey(PageKind.Topic, forumHome.toString()),
                {}, Modifier.weight(1f).fillMaxWidth(), {}, showTitle = false)
            if (state.files.isNotEmpty()) AttachmentLine(state, null)
        } else if (state.editable) {
            if (model.target.mode == PostMode.NewTopic || state.form?.titleField != null) {
                EditorInput(model.title, "Название темы", Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    enabled = !state.busy, singleLine = true)
                HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
            EditorTools(model, enabled = !state.busy, attach = if (allowFiles) {
                { picker.launch(arrayOf("*/*")) }
            } else null)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            EditorInput(model.body, "Сообщение", Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
                enabled = !state.busy)
            if (state.form?.reasonField != null || state.form == null && model.reason.text.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                EditorInput(model.reason, "Причина правки", Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    enabled = !state.busy, singleLine = true)
            }
            if (state.files.isNotEmpty()) {
                AttachmentLine(state, if (state.busy) null else model::removeFile)
            }
            if (changedForm || state.invalidSize) {
                Text(if (state.invalidSize) "Файл пуст или превышает ограничение 4PDA" else "Эта форма не принимает столько файлов", Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
            }
            if (state.draft != DraftStatus.Clean) {
                Text(
                    if (state.draft == DraftStatus.Saved) "Черновик сохранён" else "Сохраняем черновик…",
                    Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Отправить сообщение на 4PDA?") },
        text = { if (state.files.isNotEmpty()) Text("Вложений: " + state.files.size) },
        confirmButton = { TextButton(onClick = { confirm = false; model.send() }) { Text("Отправить") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } },
    )
}

@Composable
private fun EditorTools(model: EditorModel, enabled: Boolean, attach: (() -> Unit)?) {
    var styles by remember { mutableStateOf(false) }
    var argument by remember { mutableStateOf<String?>(null) }
    argument?.let { tag ->
        var value by remember { mutableStateOf("") }
        val link = tag == "url"
        val valid = value.isNotBlank() && ']' !in value && '[' !in value &&
            (!link || okhttp3.HttpUrl.Companion.run { value.trim().toHttpUrlOrNull() }
                ?.let { it.username.isEmpty() && it.password.isEmpty() } == true)
        AlertDialog(
            onDismissRequest = { argument = null },
            title = { Text(if (link) "Адрес ссылки" else "Заголовок спойлера") },
            text = { androidx.compose.material3.OutlinedTextField(
                value, { value = it }, singleLine = true,
                shape = MaterialTheme.shapes.medium, colors = formColors(), label = { Text(if (link) "https://" else "Заголовок") },
            ) },
            confirmButton = { TextButton(enabled = enabled && valid, onClick = {
                model.format("$tag=${value.trim()}")
                argument = null
            }) { Text("Вставить") } },
            dismissButton = { TextButton(onClick = { argument = null }) { Text("Отмена") } },
        )
    }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (attach != null) {
            IconButton(onClick = attach, enabled = enabled,
                modifier = Modifier.semantics { contentDescription = "Прикрепить файл" }) {
                Icon(painterResource(R.drawable.ic_attachment), null)
            }
        }
        IconButton(onClick = { model.format("b") }, enabled = enabled,
            modifier = Modifier.semantics { contentDescription = "Жирный" }) {
            Text("B", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        }
        IconButton(onClick = { model.format("i") }, enabled = enabled,
            modifier = Modifier.semantics { contentDescription = "Курсив" }) {
            Text("I", fontStyle = FontStyle.Italic, style = MaterialTheme.typography.titleMedium)
        }
        IconButton(onClick = { model.format("u") }, enabled = enabled,
            modifier = Modifier.semantics { contentDescription = "Подчеркнуть" }) {
            Text("U", textDecoration = TextDecoration.Underline, style = MaterialTheme.typography.titleMedium)
        }
        Box {
            TextButton(enabled = enabled, onClick = { styles = true }) { Text("BBCode") }
            DropdownMenu(styles, onDismissRequest = { styles = false }) {
                listOf("s" to "Зачеркнуть", "quote" to "Цитата", "spoiler" to "Спойлер",
                    "code" to "Код", "url" to "Ссылка", "img" to "Картинка").forEach { (tag, label) ->
                    MenuAction(label, { styles = false }) { model.format(tag) }
                }
                MenuAction("Спойлер с заголовком", { styles = false }) { argument = "spoiler" }
                MenuAction("Ссылка с текстом", { styles = false }) { argument = "url" }
            }
        }
    }
}

@Composable
private fun EditorInput(
    state: TextFieldState, label: String, modifier: Modifier, enabled: Boolean, singleLine: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        state = state,
        modifier = modifier.semantics { contentDescription = label },
        enabled = enabled,
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        decorator = { field ->
            Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 9.dp),
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
                if (state.text.isEmpty()) Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                field()
            }
        },
    )
}

@Composable
private fun AttachmentLine(state: EditorState, remove: ((android.net.Uri) -> Unit)?) {
    androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 112.dp)) {
        for ((uri, file) in state.files) item(key = uri.toString()) {
            FileRow(file, remove?.let { { it(uri) } })
        }
    }
}

@Composable
internal fun FileRow(file: io.github.shurshick.fourpdaplus.data.PostFile?, remove: (() -> Unit)?) {
    val context = LocalContext.current
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 42.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (file != null && file.mime.startsWith("image/")) {
                coil3.compose.AsyncImage(file.uri, null, Modifier.size(36.dp))
            } else Icon(painterResource(R.drawable.ic_attachment), null)
            Column(Modifier.weight(1f)) {
                Text(file?.name ?: "Файл недоступен. Выбери заново или убери его.",
                    maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                file?.size?.let { Text(Formatter.formatShortFileSize(context, it),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            }
            if (remove != null) IconButton(onClick = remove,
                modifier = Modifier.semantics { contentDescription = "Убрать файл " + file?.name.orEmpty() }) {
                Icon(painterResource(R.drawable.ic_close), null)
            }
        }
    }
}

@Composable
private fun CurrentFilesDialog(model: EditorModel, state: EditorState) {
    var pending by remember { mutableStateOf<io.github.shurshick.fourpdaplus.data.PublishedFile?>(null) }
    val file = pending
    if (file != null) {
        AlertDialog(onDismissRequest = { pending = null },
            title = { Text("Удалить файл с 4PDA?") },
            text = { Text("«${file.name}» исчезнет из опубликованного сообщения сразу. Ссылки BBCode на него будут убраны из черновика. Отмена правки файл не восстановит.") },
            confirmButton = { TextButton(onClick = { pending = null; model.loadFiles(file) }) {
                Text("Удалить", color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Отмена") } })
        return
    }
    AlertDialog(
        onDismissRequest = model::closeFiles,
        title = { Text("Файлы сообщения") },
        text = {
            when {
                state.changingFiles -> LinearProgressIndicator()
                state.fileError != null -> Text(state.fileError)
                state.published.isNullOrEmpty() -> Text("Нет опубликованных вложений")
                else -> androidx.compose.foundation.lazy.LazyColumn {
                    for (attachment in state.published) item(key = attachment.id) {
                        Text(attachment.name, style = MaterialTheme.typography.titleSmall)
                        androidx.compose.foundation.layout.FlowRow {
                            TextButton(onClick = { model.insertFile(attachment.bbCode(false)); model.closeFiles() }) { Text("Вставить") }
                            TextButton(onClick = { model.insertFile(attachment.bbCode(true)); model.closeFiles() }) { Text("Под спойлер") }
                            TextButton(onClick = { pending = attachment }) { Text("Удалить…", color = MaterialTheme.colorScheme.error) }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        dismissButton = { if (state.fileError != null) TextButton(onClick = { model.loadFiles() }) { Text("Обновить") } },
        confirmButton = { TextButton(enabled = !state.changingFiles, onClick = model::closeFiles) { Text("Закрыть") } },
    )
}

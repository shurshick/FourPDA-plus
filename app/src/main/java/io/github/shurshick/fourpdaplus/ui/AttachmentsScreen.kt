package io.github.shurshick.fourpdaplus.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.shurshick.fourpdaplus.data.Attachment
import io.github.shurshick.fourpdaplus.data.DownloadProblem
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.SavedDownload

@Composable
internal fun AttachmentsScreen(
    holder: AttachmentsModel,
    openPage: (PageKey) -> Unit,
    openExternal: (String) -> Unit,
    back: () -> Unit,
) {
    val model = holder.session
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var filter by rememberSaveable { mutableStateOf("") }
    var showTrace by rememberSaveable { mutableStateOf(false) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    var leaveWhenIdle by rememberSaveable { mutableStateOf(false) }
    val backAction: () -> Unit = {
        when (state.transfer) {
            is Transfer.Running -> confirmLeave = true
            is Transfer.Cancelling, is Transfer.Saving -> leaveWhenIdle = true
            else -> back()
        }
    }
    BackHandler(onBack = backAction)
    LaunchedEffect(state.busy, leaveWhenIdle) {
        if (leaveWhenIdle && !state.busy) back()
    }
    LaunchedEffect(state.busy) { if (!state.busy) confirmLeave = false }
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text("Скачивание продолжается") },
        text = { Text("Можно выйти и продолжить загрузку в фоне. Вернуться к скачиванию можно по стрелке на главной. Если уведомления разрешены, прогресс будет виден в шторке.") },
        confirmButton = {
            TextButton(onClick = {
                confirmLeave = false
                leaveWhenIdle = true
                model.cancel()
            }) { Text("Прервать и выйти") }
        },
        dismissButton = { TextButton(onClick = {
            confirmLeave = false
            if (model.background() || !state.busy) back()
            else Toast.makeText(context, "Фоновая загрузка занята или недоступна", Toast.LENGTH_LONG).show()
        }) { Text("В фоне") } },
    )
    if (showTrace && state.trace.isNotEmpty()) {
        val report = (listOf(state.network) + state.trace).joinToString("\n")
        AlertDialog(
            onDismissRequest = { showTrace = false },
            title = { Text("Сетевой отчёт") },
            text = {
                SelectionContainer(Modifier.verticalScroll(rememberScrollState())) { Text(report) }
            },
            confirmButton = {
                TextButton(onClick = { shareNetworkReport(context, "Скачивание вложения\n$report") }) { Text("Поделиться") }
            },
            dismissButton = { TextButton(onClick = { showTrace = false }) { Text("Закрыть") } },
        )
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree(), model::directorySelected)
    val download: (Attachment) -> Unit = { file ->
        model.select(file, network(context)) {
            try {
                folderPicker.launch(null)
            } catch (_: ActivityNotFoundException) {
                model.directorySelected(null)
                Toast.makeText(context, "Выбор папки недоступен", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val confirmDownload = LocalReading.current.confirmDownload
    var pending by remember(model) { mutableStateOf<Attachment?>(null) }
    pending?.let { file ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Скачать вложение?") },
            text = { Text(listOf(file.name, file.size).filter(String::isNotBlank).joinToString("\n"),
                Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(enabled = !state.busy, onClick = { pending = null; download(file) }) { Text("Скачать") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Отмена") } },
        )
    }
    val open: (SavedDownload) -> Unit = { saved ->
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, saved.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Файл сохранён. Откройте его через приложение «Файлы»", Toast.LENGTH_LONG).show()
        }
    }
    val transfer = state.transfer
    val files = state.files
    val visible = remember(files, filter) { files.orEmpty().filter { it.name.contains(filter.trim(), ignoreCase = true) } }
    Column(Modifier.fillMaxSize().imePadding()) {
        ReaderBar("Вложения", backAction) {}
        if (transfer != null) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
                    val actualName = (transfer as? Transfer.Done)?.download?.name
                    FileTitle(transfer.file, actualName)
                    DownloadStatus(
                        transfer, cancel = model::cancel, retry = { download(transfer.file) }, open = open,
                        report = if (state.trace.isEmpty()) null else ({ showTrace = true }),
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        val error = state.loadingError
        if (error != null) {
            Failure(error, false, model::fetch) { model.index?.let(openExternal) }
        } else if (files == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        val direct = model.index == null
        if (direct && transfer != null) return@Column
        if (files != null && files.size > 1) {
            SearchField("Имя файла", filter, limit = Int.MAX_VALUE) { filter = it }
        }
        LazyColumn {
            if (files?.isEmpty() == true) item { Text("В этой теме нет доступных вложений", Modifier.padding(16.dp)) }
            else if (files != null && visible.isEmpty()) item { Text("Файлы не найдены", Modifier.padding(16.dp)) }

            items(visible, key = { it.url.toString() }) { file ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        FileTitle(file)
                        file.post?.let { post ->
                            TextButton(onClick = { openPage(post) }) { Text("К сообщению") }
                        }
                    }
                    if (transfer?.file != file) {
                        androidx.compose.material3.FilledTonalButton(shape = MaterialTheme.shapes.medium, enabled = !state.busy, onClick = {
                            if (confirmDownload) pending = file else download(file)
                        }) { Text("Скачать") }
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

@Composable
private fun FileTitle(file: Attachment, actualName: String? = null) {
    Text(actualName ?: file.name, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
    if (file.size.isNotBlank() && actualName == null) {
        Text(file.size, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DownloadStatus(
    transfer: Transfer,
    cancel: () -> Unit,
    retry: () -> Unit,
    open: (SavedDownload) -> Unit,
    report: (() -> Unit)?,
) {
    val context = LocalContext.current
    when (transfer) {
        is Transfer.Running -> {
            val progress = transfer.progress
            val total = progress?.total?.takeIf { it > 0 }
            val fraction = if (progress != null && total != null) (progress.bytes.toDouble() / total).coerceIn(0.0, 1.0) else null
            val bar = Modifier.fillMaxWidth().padding(top = 8.dp)
            if (fraction == null) LinearProgressIndicator(bar)
            else LinearProgressIndicator(progress = { fraction.toFloat() }, modifier = bar)

            val label = if (progress == null) "Подключаемся…" else {
                val received = Formatter.formatShortFileSize(context, progress.bytes)
                val expected = total?.let { Formatter.formatShortFileSize(context, it) }
                if (expected == null || fraction == null) "Скачано $received"
                else "${(fraction * 100).toInt()}% · $received из $expected"
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = cancel) { Text("Отменить") }
            }
        }
        is Transfer.Cancelling -> BusyDownload("Отменяем скачивание…")
        is Transfer.Saving -> BusyDownload("Сохраняем файл…")
        is Transfer.Done -> {
            val location = if (Build.VERSION.SDK_INT >= 29) "Сохранено в папке «Загрузки»" else "Сохранено в выбранной папке"
            DownloadMessage(location)
            Text(Formatter.formatShortFileSize(context, transfer.download.bytes), style = MaterialTheme.typography.bodySmall)
            DownloadActions { Button(onClick = { open(transfer.download) }) { Text("Открыть файл") }; ReportButton(report) }
        }
        is Transfer.Cancelled -> {
            DownloadMessage("Скачивание отменено")
            DownloadActions { Button(onClick = retry) { Text("Повторить") }; ReportButton(report) }
        }
        is Transfer.Failed -> {
            val text = when (transfer.error.problem) {
                DownloadProblem.Challenge -> "4PDA запрашивает проверку браузера"
                DownloadProblem.Unavailable -> "Файл недоступен для текущей сессии"
                DownloadProblem.Http -> "Сервер ответил ошибкой"
                DownloadProblem.Redirect -> "Не удалось перейти по ссылке на файл"
                DownloadProblem.WrongContent -> "Сервер прислал неожиданный ответ"
                DownloadProblem.Timeout -> "Сервер не ответил вовремя"
                DownloadProblem.Interrupted -> "Скачивание прервалось"
                DownloadProblem.Storage -> "Не удалось записать файл"
            }
            DownloadMessage(transfer.error.status?.let { "$text · HTTP $it" } ?: text, error = true)
            DownloadActions { Button(onClick = retry) { Text("Повторить") }; ReportButton(report) }
        }
    }
}

@Composable
private fun BusyDownload(label: String) {
    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
    DownloadMessage(label)
}

@Composable
private fun DownloadMessage(label: String, error: Boolean = false) {
    Text(label, Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun DownloadActions(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun ReportButton(report: (() -> Unit)?) {
    if (report != null) TextButton(onClick = report) { Text("Сетевой отчёт") }
}

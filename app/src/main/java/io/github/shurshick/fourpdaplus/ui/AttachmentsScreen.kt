package io.github.shurshick.fourpdaplus.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.shurshick.fourpdaplus.data.Attachment
import io.github.shurshick.fourpdaplus.data.AttachmentDownloader
import io.github.shurshick.fourpdaplus.data.DownloadException
import io.github.shurshick.fourpdaplus.data.DownloadProblem
import io.github.shurshick.fourpdaplus.data.DownloadsStore
import io.github.shurshick.fourpdaplus.data.FailureReason
import io.github.shurshick.fourpdaplus.data.FetchResult
import io.github.shurshick.fourpdaplus.data.LoadFailure
import io.github.shurshick.fourpdaplus.data.NetworkTrace
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.SiteHttp
import io.github.shurshick.fourpdaplus.data.TransferProgress
import io.github.shurshick.fourpdaplus.data.attachmentIndex
import io.github.shurshick.fourpdaplus.data.parseAttachments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface Transfer {
    val file: Attachment
    data class Running(override val file: Attachment, val progress: TransferProgress? = null) : Transfer
    data class Done(override val file: Attachment, val uri: Uri) : Transfer
    data class Failed(override val file: Attachment, val error: DownloadException) : Transfer
    data class Cancelled(override val file: Attachment) : Transfer
}

internal data class AttachmentsState(
    val files: List<Attachment>? = null,
    val loadingError: LoadFailure? = null,
    val transfer: Transfer? = null,
    val trace: List<String> = emptyList(),
    val network: String = "",
)

internal class AttachmentsModel(
    private val topic: String?,
    file: Attachment?,
    private val store: DownloadsStore,
    private val http: SiteHttp,
    private val downloader: AttachmentDownloader,
) : ViewModel() {
    private val mutableState = MutableStateFlow(AttachmentsState(files = file?.let(::listOf)))
    val state = mutableState.asStateFlow()
    val index = topic?.let(::attachmentIndex)
    private var transfer: Job? = null
    var pickingFolderFor: Attachment? = null
        private set

    init {
        if (file == null) fetch()
    }

    fun fetch() {
        val url = index ?: return
        mutableState.update { it.copy(loadingError = null) }
        viewModelScope.launch {
            when (val result = http.get(url)) {
                is FetchResult.Failed -> mutableState.update { it.copy(loadingError = result.failure) }
                is FetchResult.Ok -> {
                    val files = withContext(Dispatchers.Default) { parseAttachments(result.page) }
                    val error = if (files == null) LoadFailure(FailureReason.Unexpected, result.page.millis, 200) else null
                    mutableState.update { it.copy(files = files, loadingError = error) }
                }
            }
        }
    }

    fun select(file: Attachment, network: String, requestDirectory: () -> Unit) {
        if (transfer?.isCompleted == false || pickingFolderFor != null) return
        mutableState.update { it.copy(network = network) }
        if (Build.VERSION.SDK_INT >= 29) start(file, null)
        else {
            pickingFolderFor = file
            requestDirectory()
        }
    }

    fun directorySelected(uri: Uri?) {
        val file = pickingFolderFor ?: return
        pickingFolderFor = null
        if (uri != null) start(file, uri)
    }

    fun cancel() {
        transfer?.cancel()
    }

    private fun start(file: Attachment, directory: Uri?) {
        mutableState.update { it.copy(transfer = Transfer.Running(file), trace = emptyList()) }
        transfer = viewModelScope.launch {
            val trace = NetworkTrace()
            try {
                val uri = downloader.download(file, { progress ->
                    mutableState.update { it.copy(transfer = Transfer.Running(file, progress)) }
                }, trace) { name, mime, write -> store.save(name, mime, directory, write) }
                mutableState.update { it.copy(transfer = Transfer.Done(file, uri)) }
            } catch (e: CancellationException) {
                mutableState.update { it.copy(transfer = Transfer.Cancelled(file)) }
                throw e
            } catch (e: DownloadException) {
                mutableState.update { it.copy(transfer = Transfer.Failed(file, e)) }
            } finally {
                mutableState.update { it.copy(trace = trace.lines()) }
            }
        }
    }
}

@Composable
internal fun AttachmentsScreen(
    model: AttachmentsModel,
    openPage: (PageKey) -> Unit,
    openExternal: (String) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var filter by rememberSaveable { mutableStateOf("") }
    var showTrace by rememberSaveable { mutableStateOf(false) }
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

    LazyColumn {
        item { Title("Вложения") }
        val error = state.loadingError
        val files = state.files
        if (error != null) {
            item { Failure(error, false, model::fetch) { model.index?.let(openExternal) } }
        } else if (files == null) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        } else if (files.isEmpty()) {
            item { Text("В этой теме нет доступных вложений", Modifier.padding(20.dp)) }
        }
        val visible = files.orEmpty().filter { it.name.contains(filter.trim(), ignoreCase = true) }
        if (files != null && (files.size > 1 || filter.isNotEmpty())) {
            item {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    label = { Text("Имя файла") },
                    singleLine = true,
                    enabled = state.transfer !is Transfer.Running,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            if (visible.isEmpty()) item { Text("Файлы не найдены", Modifier.padding(20.dp)) }
        }
        items(visible, key = { it.url.toString() }) { file ->
            val transfer = state.transfer
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text(file.name, style = MaterialTheme.typography.titleMedium)
                if (file.size.isNotBlank()) Text(file.size, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (transfer?.file == file) {
                    TransferRow(transfer, model::cancel, { download(file) }) { uri ->
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, "Файл сохранён. Откройте его через приложение «Файлы»", Toast.LENGTH_LONG).show()
                        }
                    }
                    if (state.trace.isNotEmpty()) {
                        TextButton(onClick = { showTrace = true }) { Text("Сетевой отчёт") }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = transfer !is Transfer.Running, onClick = { download(file) }) { Text("Скачать") }
                        file.post?.let { post -> TextButton(onClick = { openPage(post) }) { Text("Сообщение") } }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 20.dp))
        }
    }
}

@Composable
private fun TransferRow(transfer: Transfer, cancel: () -> Unit, retry: () -> Unit, open: (Uri) -> Unit) {
    when (transfer) {
        is Transfer.Running -> {
            val progress = transfer.progress
            val total = progress?.total
            if (total != null && total > 0) {
                val fraction = (progress.bytes.toDouble() / total).toFloat().coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            } else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            val label = if (progress == null) "Подключаемся…" else android.text.format.Formatter.formatFileSize(
                LocalContext.current, progress.bytes,
            )
            Text(label)
            TextButton(onClick = cancel) { Text("Отменить") }
        }
        is Transfer.Done -> {
            val location = if (Build.VERSION.SDK_INT >= 29) "Сохранено в «Загрузки»" else "Сохранено в выбранную папку"
            Text(location)
            TextButton(onClick = { open(transfer.uri) }) { Text("Открыть файл") }
        }
        is Transfer.Cancelled -> {
            Text("Скачивание отменено")
            TextButton(onClick = retry) { Text("Повторить") }
        }
        is Transfer.Failed -> {
            val text = when (transfer.error.problem) {
                DownloadProblem.Challenge -> "4PDA запрашивает проверку браузера"
                DownloadProblem.Unavailable -> "Файл недоступен для текущей сессии"
                DownloadProblem.Http -> "Сервер ответил ошибкой"
                DownloadProblem.Redirect -> "Не удалось перейти по ссылке на файл"
                DownloadProblem.WrongContent -> "Вместо файла получен неожиданный ответ"
                DownloadProblem.Timeout -> "Сервер не ответил вовремя"
                DownloadProblem.Interrupted -> "Скачивание прервалось"
                DownloadProblem.Storage -> "Не удалось сохранить файл"
            }
            Text(transfer.error.status?.let { "$text · HTTP $it" } ?: text, color = MaterialTheme.colorScheme.error)
            Button(onClick = retry) { Text("Повторить") }
        }
    }
}

package io.github.shurshick.fourpdaplus.ui

import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import android.content.Intent
import androidx.core.content.ContextCompat
import io.github.shurshick.fourpdaplus.FourPdaApp
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import io.github.shurshick.fourpdaplus.data.Attachment
import io.github.shurshick.fourpdaplus.data.AttachmentDownloader
import io.github.shurshick.fourpdaplus.data.AttachmentListResult
import io.github.shurshick.fourpdaplus.data.DownloadException
import io.github.shurshick.fourpdaplus.data.DownloadsStore
import io.github.shurshick.fourpdaplus.data.LoadFailure
import io.github.shurshick.fourpdaplus.data.NetworkTrace
import io.github.shurshick.fourpdaplus.data.SavedDownload
import io.github.shurshick.fourpdaplus.data.SiteHttp
import io.github.shurshick.fourpdaplus.data.TransferProgress
import io.github.shurshick.fourpdaplus.data.attachmentIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

internal sealed interface Transfer {
    val file: Attachment

    data class Running(override val file: Attachment, val progress: TransferProgress? = null) : Transfer
    data class Cancelling(override val file: Attachment) : Transfer
    data class Saving(override val file: Attachment) : Transfer
    data class Done(override val file: Attachment, val download: SavedDownload) : Transfer
    data class Failed(override val file: Attachment, val error: DownloadException) : Transfer
    data class Cancelled(override val file: Attachment) : Transfer
}

internal data class AttachmentsState(
    val files: List<Attachment>? = null,
    val loadingError: LoadFailure? = null,
    val transfer: Transfer? = null,
    val trace: List<String> = emptyList(),
    val network: String = "",
) {
    val busy get() = transfer is Transfer.Running || transfer is Transfer.Cancelling || transfer is Transfer.Saving
}

internal class AttachmentsModel(
    private val app: FourPdaApp,
    topic: String?,
    file: Attachment?,
    http: SiteHttp,
    downloader: AttachmentDownloader,
) : ViewModel() {
    val session = app.backgroundDownload?.takeIf { it.matches(topic, file) }
        ?: AttachmentSession(app, topic, file, app.downloads, http, downloader)

    init { session.attached++ }

    override fun onCleared() {
        session.attached--
        session.closeIfUnused()
    }
}

internal class AttachmentSession(
    private val app: FourPdaApp,
    private val topic: String?,
    file: Attachment?,
    private val store: DownloadsStore,
    private val http: SiteHttp,
    private val downloader: AttachmentDownloader,
) {
    private val scope = MainScope()
    private val owner = app.auth.account.value
    private val direct = file?.url
    var attached = 0

    val route get() = if (topic != null) "attachments/$topic" else "file/" + Uri.encode(direct.toString())
    val currentOwner get() = app.auth.account.value === owner

    fun matches(id: String?, file: Attachment?) =
        currentOwner && id == topic && file?.url == direct

    fun closeIfUnused() {
        if (attached == 0 && app.backgroundDownload !== this) scope.cancel()
    }

    fun background(): Boolean {
        if (app.backgroundDownload === this) return true
        if (app.backgroundDownload != null || state.value.transfer !is Transfer.Running) return false
        app.backgroundDownload = this
        try {
            ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
        } catch (_: IllegalStateException) {
            app.backgroundDownload = null
            return false
        } catch (_: SecurityException) {
            app.backgroundDownload = null
            return false
        }
        return true
    }

    private val mutableState = MutableStateFlow(AttachmentsState(files = file?.let(::listOf)))
    val state = mutableState.asStateFlow()
    val index = topic?.let(::attachmentIndex)
    private var task: Job? = null
    private var pickingFolderFor: Attachment? = null
    private var query: Job? = null

    init {
        scope.launch {
            app.auth.account.first { it !== owner }
            this@AttachmentSession.cancel()
            scope.cancel()
        }
        if (file == null) fetch()
    }

    fun fetch() {
        val id = topic ?: return
        if (query?.isActive == true) return
        mutableState.update { it.copy(loadingError = null) }
        query = scope.launch {
            when (val result = http.attachments(id)) {
                is AttachmentListResult.Failed -> mutableState.update { it.copy(loadingError = result.failure) }
                is AttachmentListResult.Ready -> mutableState.update { it.copy(files = result.files, loadingError = null) }
            }
        }
    }

    fun select(file: Attachment, network: String, requestDirectory: () -> Unit) {
        if (state.value.busy || pickingFolderFor != null) return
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
        val after = mutableState.updateAndGet { state ->
            val running = state.transfer as? Transfer.Running ?: return@updateAndGet state
            state.copy(transfer = Transfer.Cancelling(running.file))
        }
        if (after.transfer is Transfer.Cancelling) task?.cancel()
    }

    private fun start(file: Attachment, directory: Uri?) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val trace = NetworkTrace()
            var result: Transfer = Transfer.Cancelled(file)
            try {
                val saved = downloader.download(file, { progress ->
                    mutableState.update { state ->
                        if (state.transfer is Transfer.Running) state.copy(transfer = Transfer.Running(file, progress)) else state
                    }
                }, trace) { name, mime, write ->
                    store.save(name, mime, directory, beforePublish = {
                        ensureActive()
                        val after = mutableState.updateAndGet { state ->
                            if (state.transfer is Transfer.Running) state.copy(transfer = Transfer.Saving(file)) else state
                        }
                        if (after.transfer !is Transfer.Saving) throw CancellationException()
                        ensureActive()
                    }, write = write)
                }
                result = Transfer.Done(file, saved)
            } catch (error: DownloadException) {
                result = Transfer.Failed(file, error)
            } finally {
                task = null
                mutableState.update { it.copy(transfer = result, trace = trace.lines()) }
            }
        }
        task = job
        mutableState.update { it.copy(transfer = Transfer.Running(file), trace = emptyList()) }
        job.start()
    }
}

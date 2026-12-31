package io.github.shurshick.fourpdaplus.ui

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.shurshick.fourpdaplus.data.FailureReason
import io.github.shurshick.fourpdaplus.data.ForumAccount
import io.github.shurshick.fourpdaplus.data.LoadFailure
import io.github.shurshick.fourpdaplus.data.Page
import io.github.shurshick.fourpdaplus.data.VoteResult
import io.github.shurshick.fourpdaplus.data.PageKind
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.PageRepository
import io.github.shurshick.fourpdaplus.data.RefreshResult
import io.github.shurshick.fourpdaplus.data.newsQuery
import io.github.shurshick.fourpdaplus.data.Site
import io.github.shurshick.fourpdaplus.data.canExportReader
import io.github.shurshick.fourpdaplus.data.readerFileName
import io.github.shurshick.fourpdaplus.data.writeReaderExport
import java.io.IOException
import kotlin.time.TimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun LoadFailure?.canPollChat(): Boolean = when (this?.reason) {
    null, FailureReason.Dns, FailureReason.Timeout, FailureReason.Connection -> true
    FailureReason.Http -> httpCode in 500..599
    else -> false
}

internal data class PageState(
    val value: Page? = null,
    val loading: Boolean = true,
    val manualRefresh: Boolean = false,
    val fromCache: Boolean = false,
    val localResults: Boolean = false,
    val failure: LoadFailure? = null,
    val resolvedUrl: String? = null,

    val editor: CommunityEditor? = null,
    val changed: CommunityKind? = null,
    val voting: Boolean = false,
    val voteResult: VoteResult? = null,
    val qmsSending: Boolean = false,
    val media: List<io.github.shurshick.fourpdaplus.data.PostFile> = emptyList(),
    val mediaStatus: String? = null,
    val qmsSent: Int = 0,
    val qmsError: String? = null,
    val removalResult: String? = null,
    val newQmsPage: PageKey? = null,
    val savingPage: Boolean = false,
    val pageSaved: Boolean? = null,
)

// Shared across navigation entries, kept out of saved state and disk backups.
internal class QmsDrafts : ViewModel() {
    private var session: ForumAccount? = null
    private val fields = mutableMapOf<PageKey, TextFieldState>()

    fun selectSession(active: ForumAccount?) {
        if (session !== active) {
            session = active
            fields.clear()
        }
    }

    fun field(key: PageKey): TextFieldState = fields.getOrPut(key) { TextFieldState() }
}

internal class PageViewModel(
    private val key: PageKey,
    private val repository: PageRepository,
    val qmsDraft: TextFieldState = TextFieldState(),
    private val app: io.github.shurshick.fourpdaplus.FourPdaApp? = null,
) : ViewModel() {
    private val mutableState = MutableStateFlow(PageState())
    val state = mutableState.asStateFlow()
    private var exportPage: Page.Reader? = null
    private var refreshJob: Job? = null
    private var signaturesChecked: Page.Reader? = null

    init {
        refreshJob = viewModelScope.launch {
            val started = TimeSource.Monotonic.markNow()
            val cached = repository.cached(key)
            if (cached != null) {
                val fresh = !repository.refreshCached && System.currentTimeMillis() - cached.storedAt in 0 until 60_000
                mutableState.value = mutableState.value.copy(
                    cached.value, loading = !fresh, fromCache = true, resolvedUrl = cached.url,
                )
                Log.d("FourPda", "${key.kind} cache ${started.elapsedNow().inWholeMilliseconds} ms")
                if (fresh) return@launch
            }
            fetch()
        }
    }

    fun preparePageExport(page: Page.Reader): String? {
        if (!key.kind.canExportReader || exportPage != null || state.value.savingPage) return null
        exportPage = page
        return readerFileName(page)
    }

    fun savePage(resolver: ContentResolver, uri: Uri?, savedPage: suspend (String) -> Unit = {}) {
        val page = exportPage
        exportPage = null
        if (uri == null) return
        mutableState.update { it.copy(savingPage = true, pageSaved = null) }
        viewModelScope.launch {
            val saved = try {
                writeReaderExport(resolver, uri, key, page)
                if (page != null) savedPage(page.title)
                true
            } catch (_: IOException) {
                false
            } catch (_: RuntimeException) {
                // Keep coroutine cancellation distinct from provider errors.
                currentCoroutineContext().ensureActive()
                false
            }
            mutableState.update { it.copy(savingPage = false, pageSaved = saved) }
        }
    }

    fun pageSaveMessageShown() {
        mutableState.update { it.copy(pageSaved = null) }
    }

    fun rememberPost(url: String, post: String, viewedAt: Long) {
        viewModelScope.launch { repository.rememberPost(key, url, post, viewedAt) }
    }

    private var polling: Job? = null
    private var failedPolls = 0

    suspend fun pollChat() = coroutineScope {
        val current = state.value
        if (current.value !is Page.QmsChat || current.loading || current.qmsSending ||
            !current.failure.canPollChat() || failedPolls >= 3 || polling?.isActive == true) return@coroutineScope
        polling = coroutineContext.job
        fetch()
        failedPolls = if (state.value.failure == null) 0 else failedPolls + 1
    }

    fun changeShown() { mutableState.update { it.copy(changed = null) } }

    fun openCommunity(action: CommunityEditor) {
        if (state.value.editor != null) return
        mutableState.update { it.copy(editor = action) }
        if (action.kind == CommunityKind.Profile) loadProfile()
    }

    fun loadProfile() {
        val edit = state.value.editor ?: return
        if (edit.busy || edit.kind != CommunityKind.Profile) return
        val loading = edit.copy(busy = true, error = null)
        mutableState.update { it.copy(editor = loading) }
        viewModelScope.launch {
            val form = repository.community.profile()
            mutableState.update {
                if (it.editor !== loading) it else it.copy(editor = edit.copy(
                    profile = form, fields = form?.values.orEmpty(), error = if (form == null) "Не удалось открыть форму 4PDA" else null))
            }
        }
    }

    fun changeCommunity(edit: CommunityEditor?) {
        val current = state.value.editor ?: return
        if (!current.busy || current.profile == null && current.kind == CommunityKind.Profile && edit == null)
            mutableState.update { it.copy(editor = edit) }
    }

    fun submitCommunity() {
        val edit = state.value.editor ?: return
        if (!edit.confirm || edit.busy || !edit.valid) return
        val source = Site.link(key.url, key.url) ?: return
        mutableState.update { it.copy(editor = edit.copy(busy = true, confirm = false)) }
        viewModelScope.launch {
            val api = repository.community
            val ok = when (edit.kind) {
                CommunityKind.Profile -> api.saveProfile(requireNotNull(edit.profile), edit.fields)
                CommunityKind.Comment -> api.comment(source, edit.id, edit.text)
                CommunityKind.Like -> api.like(source, edit.id)
            }
            if (ok) {
                mutableState.update { it.copy(editor = null) }
                refreshJob?.join()
                refresh()
                refreshJob?.join()
                mutableState.update { it.copy(changed = edit.kind) }
            } else {
                mutableState.update { it.copy(editor = edit.copy(confirm = false,
                    error = "4PDA не подтвердил изменение. Проверь страницу перед повтором.")) }
            }
        }
    }

    fun refresh() {
        val current = state.value
        if (current.qmsSending) return
        if (current.loading) {
            if (current.value != null) mutableState.update { it.copy(manualRefresh = true) }
            return
        }
        polling?.cancel()
        failedPolls = 0
        mutableState.update { it.copy(loading = true, manualRefresh = true, failure = null) }
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch { fetch() }
    }

    // Fetch the desktop layout only when someone opens a post menu.
    suspend fun loadSignatures(page: Page.Reader) {
        val current = state.value
        if (current.loading || current.value !== page || signaturesChecked === page) return
        val enriched = repository.topicSignatures(key, current.resolvedUrl ?: key.url, page)
        if (state.value.value !== page) return
        signaturesChecked = enriched
        if (enriched !== page) mutableState.update { it.copy(value = enriched) }
    }

    suspend fun reputationForm(action: io.github.shurshick.fourpdaplus.data.ReputationAction): io.github.shurshick.fourpdaplus.data.ReputationForm? {
        val page = state.value.value as? Page.Reader ?: return null
        return if (action in page.reputationActions) repository.loadReputation(action) else null
    }

    suspend fun submitReputation(form: io.github.shurshick.fourpdaplus.data.ReputationForm, reason: String): String {
        val page = state.value.value as? Page.Reader
        if (page == null || form.action !in page.reputationActions) return "Обновите тему"
        return repository.changeReputation(form, reason)
    }

    fun vote(post: String, positive: Boolean) {
        val current = mutableState.value
        val page = current.value as? Page.Reader ?: return
        if (key.kind != PageKind.Topic || current.voting || post !in page.votable) return
        mutableState.update { it.copy(voting = true) }
        viewModelScope.launch {
            val result = repository.vote(post, positive)
            mutableState.update { it.copy(voting = false, voteResult = result) }
        }
    }

    fun voteShown() { mutableState.update { it.copy(voteResult = null) } }

    private fun ownsTopic(topic: String) = key.kind == PageKind.Topic &&
        io.github.shurshick.fourpdaplus.data.topicId(key.url) == topic

    suspend fun moderation(topic: String, url: okhttp3.HttpUrl) =
        if (ownsTopic(topic)) repository.moderation(topic, url) else null

    suspend fun moderate(form: io.github.shurshick.fourpdaplus.data.ModerationForm, ids: Set<String>, destination: String?): Boolean {
        if (!ownsTopic(form.topic)) return false
        val accepted = repository.moderate(form, ids, destination)
        refresh()
        return accepted
    }

    fun clearQmsError() {
        if (mutableState.value.qmsError != null) mutableState.update { it.copy(qmsError = null) }
    }

    fun createQms(title: String, text: String) {
        val current = mutableState.value
        val recipient = (current.value as? Page.Listing)?.qmsRecipient ?: return
        if (current.loading || current.qmsSending || title.isBlank() || text.isBlank()) return
        withUploads(current) { ids ->
            val result = repository.beginQms(key, recipient, title.trim(), text.trim(), ids)
            mutableState.update {
                it.copy(qmsSending = false, newQmsPage = result, qmsError =
                    if (result == null) "4PDA не подтвердил создание диалога. Обнови список перед повтором." else null)
            }
        }
    }

    // Scope private text to this session and back stack entry, never the saved-state Bundle.
    class NewDialog {
        val title = TextFieldState()
        val message = TextFieldState()
    }
    var newDialog by androidx.compose.runtime.mutableStateOf<NewDialog?>(null)
        private set

    fun openDialog() {
        if (newDialog == null) newDialog = NewDialog()
    }

    fun qmsDialogHandled() {
        newDialog = null
        state.value.media.forEach { discardPhoto(it.uri) }
        uploaded.clear()
        mutableState.update { it.copy(newQmsPage = null, qmsError = null, media = emptyList()) }
    }

    fun removeQms(item: io.github.shurshick.fourpdaplus.data.QmsRemoval) {
        val current = state.value
        val content = current.value ?: return
        if (current.qmsSending || current.loading || key.kind != PageKind.Qms) return
        polling?.cancel()
        mutableState.value = current.copy(qmsSending = true)
        viewModelScope.launch {
            val result = repository.removeQms(key, item, content)
            mutableState.update {
                it.copy(qmsSending = false, value = result ?: content, removalResult =
                    if (result == null) "4PDA не подтвердил удаление. Обновите список."
                    else if (item.thread) "Диалог удалён" else "Сообщение удалено")
            }
        }
    }

    fun removalShown() { mutableState.update { it.copy(removalResult = null) } }

    private val uploaded = mutableMapOf<Uri, String>()
    private var uploading: Job? = null

    private val photos = mutableMapOf<Uri, java.io.File>()

    suspend fun preparePhoto(): Uri {
        val context = requireNotNull(app)
        val file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val folder = java.io.File(context.cacheDir, "shared-images").apply { mkdirs() }
            java.io.File.createTempFile("QMS-", ".jpg", folder)
        }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".images", file)
        photos[uri] = file
        return uri
    }

    fun discardPhoto(uri: Uri) {
        val file = photos.remove(uri) ?: return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { file.delete() }
    }

    fun selectMedia(uris: List<Uri>) {
        val store = app?.drafts ?: return
        if (state.value.qmsSending || uris.isEmpty()) return
        mutableState.update { it.copy(qmsSending = true, qmsError = null) }
        viewModelScope.launch {
            val files = uris.distinct().mapNotNull { store.openAttachment(it) }
            val invalid = files.size != uris.distinct().size || files.any { it.size == 0L }
            if (invalid) uris.forEach(::discardPhoto)
            mutableState.update { old ->
                if (invalid) {
                    old.copy(qmsSending = false, qmsError = "Файл пуст или недоступен. Список не изменён.")
                } else old.copy(qmsSending = false, media = (old.media + files).distinctBy { it.uri })
            }
        }
    }

    fun removeMedia(uri: Uri) {
        if (state.value.qmsSending) return
        discardPhoto(uri)
        uploaded.remove(uri)
        mutableState.update { old -> old.copy(media = old.media.filterNot { it.uri == uri }, qmsError = null) }
    }

    fun cancelMedia() {
        if (state.value.mediaStatus != null) uploading?.cancel()
    }

    private fun withUploads(current: PageState, submit: suspend (List<String>) -> Unit) {
        mutableState.value = current.copy(qmsSending = true, qmsError = null)
        uploading = viewModelScope.launch {
            val ids = mutableListOf<String>()
            try {
                for ((index, file) in current.media.withIndex()) {
                    val label = "Файл " + (index + 1) + " из " + current.media.size
                    mutableState.update { it.copy(mediaStatus = label) }
                    val id = uploaded[file.uri] ?: repository.uploadMedia(key, file, requireNotNull(app).contentResolver) { percent ->
                        mutableState.update { if (it.mediaStatus == null) it else it.copy(mediaStatus = "$label · $percent%") }
                    }
                    if (id == null) {
                        mutableState.update { it.copy(qmsSending = false, mediaStatus = null,
                            qmsError = "4PDA не принял файл «" + file.name + "». Сообщение не отправлено.") }
                        return@launch
                    }
                    uploaded[file.uri] = id
                    ids.add(id)
                }
                ensureActive()
            } catch (e: kotlinx.coroutines.CancellationException) {
                mutableState.update { it.copy(mediaStatus = null, qmsSending = false, qmsError = "Загрузка отменена") }
                throw e
            }
            mutableState.update { it.copy(mediaStatus = null) }
            uploaded.clear()
            submit(ids)
        }
    }

    fun sendQms() {
        val current = mutableState.value
        val chat = current.value as? Page.QmsChat ?: return
        val text = qmsDraft.text.toString().trim()
        if (current.loading || current.qmsSending || (text.isEmpty() && current.media.isEmpty())) return
        polling?.cancel()
        withUploads(current) { ids ->
            val result = repository.sendQms(key, chat, text, ids)
            if (result != null) failedPolls = 0
            if (result != null) current.media.forEach { discardPhoto(it.uri) }
            if (result != null && qmsDraft.text.toString().trim() == text) qmsDraft.clearText()
            mutableState.update {
                if (result == null) it.copy(qmsSending = false,
                    qmsError = "4PDA не подтвердил отправку. Обнови диалог перед повтором.")
                else it.copy(value = result, media = emptyList(), qmsSending = false, qmsSent = it.qmsSent + 1, failure = null)
            }
        }
    }

    private suspend fun fetch() {
        when (val result = repository.refresh(key)) {
            is RefreshResult.Content -> {
                Log.d("FourPda", "${key.kind} response ${result.responseMillis} ms")
                mutableState.value = mutableState.value.copy(
                    result.value,
                    loading = false, manualRefresh = false,
                    fromCache = false, localResults = false,
                    failure = if (result.saved) null else LoadFailure(FailureReason.Storage, 0),
                    resolvedUrl = result.url,
                )
                signaturesChecked = null
            }
            is RefreshResult.Failed -> {
                Log.d("FourPda", "${key.kind} ${result.failure}")
                val previous = state.value
                val local = if ((previous.value == null || previous.localResults) &&
                    result.failure.reason in setOf(FailureReason.Challenge, FailureReason.Connection,
                        FailureReason.Timeout, FailureReason.Dns)) {
                    key.newsQuery()?.let { repository.localNews(it) }
                } else null
                mutableState.update {
                    it.copy(value = local ?: it.value, localResults = local != null || it.localResults,
                        loading = false, manualRefresh = false, failure = result.failure)
                }
            }
        }
    }
}

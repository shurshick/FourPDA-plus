package io.github.shurshick.fourpdaplus.ui

import android.content.ContentResolver
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.shurshick.fourpdaplus.data.ComposerTarget
import io.github.shurshick.fourpdaplus.data.addressedReply
import io.github.shurshick.fourpdaplus.data.FavoritesFailure
import io.github.shurshick.fourpdaplus.data.ForumAccount
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.PublishedFile
import io.github.shurshick.fourpdaplus.data.PostComposer
import io.github.shurshick.fourpdaplus.data.PostDraft
import io.github.shurshick.fourpdaplus.data.PostDraftStore
import io.github.shurshick.fourpdaplus.data.PostFile
import io.github.shurshick.fourpdaplus.data.PostForm
import io.github.shurshick.fourpdaplus.data.PostMode
import io.github.shurshick.fourpdaplus.data.postBody
import io.github.shurshick.fourpdaplus.data.draftPaths
import io.github.shurshick.fourpdaplus.data.draftValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class DraftStatus { Clean, Saving, Saved }

internal data class EditorState(
    val form: PostForm? = null,
    val restored: Boolean = false,
    val signature: Boolean? = null,
    val emoticons: Boolean? = null,
    val files: Map<Uri, PostFile?> = emptyMap(),
    val attachmentUri: String? = null,
    val loading: Boolean = true,
    val readingFile: Boolean = false,
    val sending: Boolean = false,
    val filePanel: Boolean = false,
    val published: List<PublishedFile>? = null,
    val fileError: String? = null,
    val changingFiles: Boolean = false,
    val progress: String? = null,
    val leaving: Boolean = false,
    val draft: DraftStatus = DraftStatus.Clean,
    val message: String? = null,
    val posted: PageKey? = null,
) {
    val editable get() = restored || form != null
    val busy get() = readingFile || sending || leaving || changingFiles
    val missingAttachment get() = files.values.any { it == null }
    val invalidSize get(): Boolean {
        val max = form?.hidden?.firstOrNull { it.first == "MAX_FILE_SIZE" }?.second?.toLongOrNull()?.takeIf { it > 0 }
        return files.values.any { file -> file?.size?.let { it == 0L || (max != null && it > max) } == true }
    }
    val rejectedFiles get() = files.isNotEmpty() && form != null &&
        (form.fileField == null || files.size > 1 && !form.fileField.endsWith("[]"))
}

internal class EditorModel(
    val target: ComposerTarget,
    private val account: ForumAccount,
    private val api: PostComposer,
    private val drafts: PostDraftStore,
    private val resolver: ContentResolver,
) : ViewModel() {
    val body = TextFieldState()
    val title = TextFieldState()
    val reason = TextFieldState()
    private val mutable = MutableStateFlow(EditorState())
    val state = mutable.asStateFlow()
    private val writes = Mutex()
    private var lastSaved: PostDraft? = null
    private var draftRead = false
    private var draftStored = false
    private var pendingSave: Job? = null

    init {
        viewModelScope.launch { fetchForm() }
        viewModelScope.launch {
            snapshotFlow { Triple(body.text.toString(), title.text.toString(), reason.text.toString()) }
                .drop(1).collect { scheduleSave() }
        }
    }

    fun load() {
        if (state.value.loading || state.value.busy) return
        mutable.update { it.copy(loading = true, message = null) }
        viewModelScope.launch { fetchForm() }
    }

    private suspend fun fetchForm() {
        if (!draftRead && !restoreDraft()) return
        try {
            val prior = lastSaved
            val legacyEmptyQuote = target.mode == PostMode.Quote && prior != null &&
                prior.body.isBlank() && prior.signature == null && prior.emoticons == null && prior.attachmentUri == null
            val form = api.load(target, fillQuote = !state.value.restored || legacyEmptyQuote)
            val restored = state.value.restored
            if (legacyEmptyQuote && body.text.isBlank()) body.setTextAndPlaceCursorAtEnd(form.text)
            if (!restored) {
                body.setTextAndPlaceCursorAtEnd(form.text)
                title.setTextAndPlaceCursorAtEnd(form.title)
                reason.setTextAndPlaceCursorAtEnd(form.reason)
            }
            mutable.update { editor ->
                editor.copy(form = form, loading = false,
                    signature = form.signature?.let { editor.signature ?: it },
                    emoticons = form.emoticons?.let { editor.emoticons ?: it })
            }
            // Form defaults alone never turn a pristine form into a local draft.
            if (!restored) lastSaved = snapshot()
            if (!restored) target.nick?.let { body.setTextAndPlaceCursorAtEnd(addressedReply(body.text.toString(), it)) }
            target.selectionQuote?.let { excerpt ->
                val priorText = body.text.toString()
                if (!priorText.contains(excerpt.trim())) {
                    val separator = if (priorText.isBlank() || priorText.endsWith('\n')) "" else "\n"
                    body.setTextAndPlaceCursorAtEnd(priorText + separator + excerpt)
                }
            }
        } catch (_: FavoritesFailure) {
            mutable.update { it.copy(loading = false, message = "4PDA не открыл форму. Проверь вход, сеть и права.") }
        }
    }

    private suspend fun restoreDraft(): Boolean = try {
        drafts.get(account.id, target.draftKey)?.let { draft ->
            val files = draft.attachmentUri.draftPaths().map { it.toUri() }.associateWith { drafts.openAttachment(it) }
            lastSaved = draft
            draftStored = true
            body.setTextAndPlaceCursorAtEnd(target.nick?.let { addressedReply(draft.body, it) } ?: draft.body)
            title.setTextAndPlaceCursorAtEnd(draft.title)
            reason.setTextAndPlaceCursorAtEnd(draft.reason)
            mutable.update {
                it.copy(restored = true, signature = draft.signature, emoticons = draft.emoticons,
                    attachmentUri = draft.attachmentUri, files = files, draft = DraftStatus.Saved)
            }
        }
        draftRead = true
        true
    } catch (_: SQLiteException) {
        mutable.update { it.copy(loading = false, message = "Не удалось прочитать черновик") }
        false
    }

    fun canSend(s: EditorState): Boolean {
        val form = s.form ?: return false
        return !s.loading && !s.busy && !s.missingAttachment && body.text.isNotBlank() &&
            (form.titleField == null || title.text.isNotBlank()) && !s.rejectedFiles && !s.invalidSize
    }

    fun toggleSignature() {
        mutable.update { it.copy(signature = it.signature?.not()) }
        scheduleSave()
    }

    fun toggleEmoticons() {
        mutable.update { it.copy(emoticons = it.emoticons?.not()) }
        scheduleSave()
    }

    fun selectFiles(uris: List<Uri>) {
        if (uris.isEmpty() || state.value.busy) return
        mutable.update { it.copy(readingFile = true, message = null) }
        viewModelScope.launch {
            try {
                val files = uris.distinct().associateWith { drafts.openAttachment(it) }
                if (files.values.any { it == null }) {
                    mutable.update { it.copy(message = "Не удалось открыть выбранный файл") }
                    return@launch
                }
                writes.withLock {
                    val draft = snapshot()
                    val path = drafts.attach(draft, files.keys.toList())
                    val retained = files.keys.all { it.toString() in path.draftPaths() }
                    lastSaved = draft.copy(attachmentUri = path)
                    draftStored = true
                    mutable.update { it.copy(files = it.files + files, attachmentUri = path, draft = DraftStatus.Saved,
                        message = if (retained) null else "Файл доступен до закрытия редактора") }
                }
            } catch (_: SQLiteException) {
                mutable.update { it.copy(message = "Не удалось сохранить вложение в черновике") }
            } finally {
                mutable.update { it.copy(readingFile = false) }
                scheduleSave()
            }
        }
    }

    fun removeFile(uri: Uri) {
        if (state.value.busy) return
        mutable.update { it.copy(files = it.files - uri, attachmentUri = (it.attachmentUri.draftPaths() - uri.toString()).draftValue(), message = null) }
        scheduleSave()
    }

    fun closeFiles() {
        if (!state.value.changingFiles) mutable.update { it.copy(filePanel = false, published = null, fileError = null) }
    }

    fun loadFiles(remove: PublishedFile? = null) {
        val current = state.value
        if (current.busy || current.form == null || target.mode != PostMode.Edit) return
        if (current.form.hidden.none { it.first == "p" && it.second == target.post }) {
            mutable.update { it.copy(message = "4PDA не подтвердил номер редактируемого сообщения") }
            return
        }
        if (remove != null && current.published?.contains(remove) != true) return
        mutable.update { it.copy(filePanel = true, changingFiles = true, fileError = null) }
        viewModelScope.launch {
            fun active() = account.cookies.memberId() == account.id
            val files = when {
                !active() -> null
                remove != null -> api.removePublished(target, remove, ::active)
                else -> api.currentFiles(target)?.takeIf { active() }
            }
            if (remove != null && files != null) {
                val pattern = Regex("""\[attachment=${remove.id}:[^\]\r\n]*\]""", RegexOption.IGNORE_CASE)
                val updated = body.text.toString().replace(pattern, "")
                if (updated != body.text.toString()) body.setTextAndPlaceCursorAtEnd(updated)
            }
            mutable.update { it.copy(changingFiles = false, published = files, fileError = when {
                files != null -> null
                remove != null -> "Удаление не подтверждено. Обнови список файлов."
                else -> "Не удалось получить список вложений"
            }) }
            scheduleSave()
        }
    }

    fun insertFile(tag: String) {
        if (state.value.busy) return
        body.edit {
            val start = selection.min
            replace(start, selection.max, tag)
            selection = TextRange(start + tag.length)
        }
    }

    fun format(tag: String) {
        if (state.value.busy) return
        body.edit {
            val start = selection.min
            val end = selection.max
            val opening = "[$tag]"
            replace(end, end, "[/${tag.substringBefore('=')}]")
            replace(start, start, opening)
            selection = TextRange(start + opening.length, end + opening.length)
        }
    }

    fun saveAndLeave(leave: () -> Unit) {
        val current = state.value
        if (current.busy) return
        if (!current.editable) {
            leave()
            return
        }
        mutable.update { it.copy(leaving = true) }
        pendingSave?.cancel()
        viewModelScope.launch {
            val saved = writes.withLock { saveCurrent() }
            mutable.update { it.copy(leaving = false) }
            if (saved) leave()
        }
    }

    fun send() {
        val old = state.value
        val form = old.form ?: return
        if (!canSend(old)) return
        if (account.cookies.memberId() != account.id) {
            mutable.update { it.copy(message = "Сессия 4PDA завершилась. Войди снова.") }
            return
        }
        mutable.update { it.copy(sending = true, message = null) }
        pendingSave?.cancel()
        viewModelScope.launch {
            try {
                if (!writes.withLock { saveCurrent() }) return@launch
                val draft = snapshot()
                val request = postBody(form, draft.body, draft.title, draft.reason,
                    old.signature == true, old.emoticons == true, resolver, old.files.values.filterNotNull()) { index, percent ->
                    mutable.update {
                        if (!it.sending) it else it.copy(progress = "Файл " + (index + 1) + " из " + old.files.size + " · $percent%")
                    }
                }
                val destination = api.submit(target, form, request)
                try { writes.withLock { drafts.remove(account.id, target.draftKey) } } catch (_: SQLiteException) { }
                mutable.update { it.copy(posted = destination) }
            } catch (_: FavoritesFailure) {
                mutable.update {
                    it.copy(message = "4PDA не подтвердил отправку. Проверь тему перед повтором. Черновик сохранён.")
                }
            } catch (_: IllegalArgumentException) {
                mutable.update { it.copy(message = "Форма 4PDA не принимает часть данных черновика.") }
            } finally {
                mutable.update { it.copy(sending = false, progress = null) }
            }
        }
    }

    private fun snapshot(): PostDraft {
        val editor = state.value
        return PostDraft(account.id, target.draftKey, body.text.toString(), title.text.toString(),
            reason.text.toString(), editor.signature, editor.emoticons, editor.attachmentUri)
    }

    private fun scheduleSave() {
        val editor = state.value
        if (!editor.editable || editor.busy || editor.posted != null) return
        pendingSave?.cancel()
        if (snapshot() == lastSaved && !writes.isLocked) {
            if (editor.draft == DraftStatus.Saving) updateDraftStatus()
            return
        }
        mutable.update { it.copy(draft = DraftStatus.Saving) }
        pendingSave = viewModelScope.launch {
            delay(350)
            writes.withLock {
                if (!state.value.busy && state.value.posted == null) withContext(NonCancellable) { saveCurrent() }
            }
        }
    }

    private fun updateDraftStatus() {
        mutable.update { it.copy(draft = if (draftStored) DraftStatus.Saved else DraftStatus.Clean) }
    }

    private suspend fun saveCurrent(): Boolean {
        val draft = snapshot()
        if (draft == lastSaved) {
            updateDraftStatus()
            return true
        }
        return try {
            drafts.save(draft)
            lastSaved = draft
            draftStored = true
            if (draft == snapshot()) updateDraftStatus()
            true
        } catch (_: SQLiteException) {
            mutable.update { it.copy(message = "Не удалось сохранить черновик", draft = DraftStatus.Clean) }
            false
        }
    }
}

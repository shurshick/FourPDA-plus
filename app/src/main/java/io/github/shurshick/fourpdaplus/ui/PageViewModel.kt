package io.github.shurshick.fourpdaplus.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.shurshick.fourpdaplus.data.FailureReason
import io.github.shurshick.fourpdaplus.data.LoadFailure
import io.github.shurshick.fourpdaplus.data.Page
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.PageRepository
import io.github.shurshick.fourpdaplus.data.RefreshResult
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class PageState(
    val value: Page? = null,
    val loading: Boolean = true,
    val fromCache: Boolean = false,
    val failure: LoadFailure? = null,
)

internal class PageViewModel(private val key: PageKey, private val repository: PageRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(PageState())
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            val started = TimeSource.Monotonic.markNow()
            val cached = repository.cached(key)
            if (cached != null) {
                val fresh = !repository.refreshCached && System.currentTimeMillis() - cached.storedAt in 0 until 60_000
                mutableState.value = PageState(cached.value, loading = !fresh, fromCache = true)
                Log.d("FourPda", "${key.kind} cache ${started.elapsedNow().inWholeMilliseconds} ms")
                if (fresh) return@launch
            }
            fetch()
        }
    }

    fun refresh() {
        if (mutableState.value.loading) return
        mutableState.update { it.copy(loading = true, failure = null) }
        viewModelScope.launch { fetch() }
    }

    private suspend fun fetch() {
        when (val result = repository.refresh(key)) {
            is RefreshResult.Content -> {
                Log.d("FourPda", "${key.kind} response ${result.responseMillis} ms")
                mutableState.value = PageState(
                    result.value,
                    loading = false,
                    failure = if (result.saved) null else LoadFailure(FailureReason.Storage, 0),
                )
            }
            is RefreshResult.Failed -> {
                Log.d("FourPda", "${key.kind} ${result.failure}")
                mutableState.update { it.copy(loading = false, failure = result.failure) }
            }
        }
    }
}

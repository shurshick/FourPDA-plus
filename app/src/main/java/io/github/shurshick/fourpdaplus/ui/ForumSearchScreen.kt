package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.shurshick.fourpdaplus.data.Entry
import io.github.shurshick.fourpdaplus.data.FavoritesFailure
import io.github.shurshick.fourpdaplus.data.LoadFailure
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.SearchQuery
import io.github.shurshick.fourpdaplus.data.SiteHttp
import io.github.shurshick.fourpdaplus.data.searchForum
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl

internal data class ForumSearchState(
    val entries: List<Entry>? = null,
    val loading: Boolean = false,
    val error: LoadFailure? = null,
    val next: HttpUrl? = null,
    val url: HttpUrl? = null,
    val failedPage: HttpUrl? = null,
)

internal class ForumSearchModel(private val http: SiteHttp) : ViewModel() {
    private val mutable = MutableStateFlow(ForumSearchState())
    val state = mutable.asStateFlow()
    private var request: Job? = null

    fun start(query: SearchQuery) = load(query.url(), false)
    fun next() = state.value.next?.let { load(it, true) }
    fun retry() {
        val previous = state.value
        previous.failedPage?.let { load(it, it != previous.url && previous.entries != null) }
    }

    private fun load(url: HttpUrl, append: Boolean) {
        request?.cancel()
        val old = state.value
        mutable.value = if (append) old.copy(loading = true, error = null) else ForumSearchState(loading = true, url = url)
        request = viewModelScope.launch {
            mutable.value = try {
                val page = searchForum(http, url)
                val entries = if (append) (old.entries.orEmpty() + page.entries).distinctBy(Entry::key) else page.entries
                ForumSearchState(entries = entries, next = page.next?.takeUnless { append && entries.size == old.entries?.size },
                    url = if (append) old.url else url)
            } catch (e: FavoritesFailure) {
                mutable.value.copy(loading = false, error = e.failure, failedPage = url)
            }
        }
    }
}

@Composable
internal fun ForumSearchScreen(
    model: ForumSearchModel,
    forum: String?,
    topic: String?,
    initialAuthor: String,
    initialPosts: Boolean,
    initialAuthorId: String?,
    open: (PageKey) -> Unit,
    external: (String) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var author by rememberSaveable { mutableStateOf(initialAuthor) }
    var source by rememberSaveable { mutableStateOf(if (topic != null || initialAuthor.isNotBlank() && initialPosts) "pst" else "all") }
    var sort by rememberSaveable { mutableStateOf("dd") }
    var subforums by rememberSaveable { mutableStateOf(true) }
    var posts by rememberSaveable { mutableStateOf(initialPosts) }
    var filters by rememberSaveable { mutableStateOf(initialAuthor.isNotBlank()) }
    fun currentQuery() = SearchQuery(query, author, forum, topic, subforums, source, sort, posts,
        authorId = initialAuthorId.takeIf { author == initialAuthor })
    LaunchedEffect(model, initialAuthor, initialAuthorId) {
        if (initialAuthor.isNotBlank() && state.url == null) {
            model.start(currentQuery())
        }
    }
    val sources = mapOf("all" to "Везде", "top" to "В заголовках", "pst" to "В сообщениях")
    val sorts = mapOf("dd" to "Сначала новые", "da" to "Сначала старые", "rel" to "По релевантности")

    LazyColumn(Modifier.imePadding()) {

        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(query, { query = it.take(255) }, Modifier.fillMaxWidth(), shape = androidx.compose.material3.MaterialTheme.shapes.medium, colors = formColors(), label = { Text("Поисковый запрос") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(shape = androidx.compose.material3.MaterialTheme.shapes.medium, onClick = {
                        model.start(currentQuery())
                    }, enabled = !state.loading && (query.isNotBlank() || author.isNotBlank())) { Text("Искать") }
                    TextButton(onClick = { filters = !filters }) { Text("Параметры") }
                }
                if (filters) {
                    OutlinedTextField(author, { author = it.take(255) }, Modifier.fillMaxWidth(), shape = androidx.compose.material3.MaterialTheme.shapes.medium, colors = formColors(), label = { Text("Автор") }, singleLine = true)
                    OptionMenu("Искать", sources.getValue(source), sources.keys.toList(), sources::getValue) { source = it }
                    OptionMenu("Сортировка", sorts.getValue(sort), sorts.keys.toList(), sorts::getValue) { sort = it }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(posts, { posts = !posts }, { Text(if (posts) "Результаты сообщениями" else "Результаты темами") })
                        if (forum != null) FilterChip(subforums, { subforums = !subforums }, { Text("В подразделах") })
                    }
                }
            }
        }
        if (state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        state.error?.let { error ->
            item { Failure(error, false, { model.retry() }) { state.failedPage?.let { external(it.toString()) } } }
        }
        if (state.entries?.isEmpty() == true) item { Text("Ничего не найдено", Modifier.padding(20.dp)) }
        items(state.entries.orEmpty(), key = { it.key.url }) { entry -> EntryRow(entry) { open(entry.key) } }
        if (state.next != null) item { TextButton(onClick = { model.next() }, enabled = !state.loading) { Text("Следующие результаты") } }
    }
}

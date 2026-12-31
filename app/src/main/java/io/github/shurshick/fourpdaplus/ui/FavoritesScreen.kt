package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import io.github.shurshick.fourpdaplus.data.matchesFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.shurshick.fourpdaplus.data.Favorite
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.FavoriteChange
import io.github.shurshick.fourpdaplus.data.FavoritesFailure
import io.github.shurshick.fourpdaplus.data.FavoritesCache
import io.github.shurshick.fourpdaplus.data.FavoritesPage
import io.github.shurshick.fourpdaplus.data.favoriteSnapshot
import io.github.shurshick.fourpdaplus.data.parseFavoriteSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.database.sqlite.SQLiteException
import org.json.JSONException
import io.github.shurshick.fourpdaplus.data.FavoritesRepository
import io.github.shurshick.fourpdaplus.data.ListingOptions
import io.github.shurshick.fourpdaplus.data.LoadFailure
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.PageKind
import io.github.shurshick.fourpdaplus.data.topicId
import io.github.shurshick.fourpdaplus.data.Subscription
import io.github.shurshick.fourpdaplus.data.TopicFilter
import io.github.shurshick.fourpdaplus.data.TopicOrder
import io.github.shurshick.fourpdaplus.data.favoritesUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl

internal data class FavoritesState(
    val items: List<Favorite> = emptyList(),
    val next: HttpUrl? = null,
    val loaded: Boolean = false,
    val cached: Boolean = false,
    val loading: Boolean = false,
    val background: Boolean = false,
    val updating: Boolean = false,
    val failure: LoadFailure? = null,
    val options: ListingOptions = ListingOptions(),
    val displayed: List<Favorite> = items,
)

private fun List<Favorite>.ordered(options: ListingOptions) =
    if (options.unreadFirst) sortedByDescending { it.entry.unread } else this

internal class FavoritesModel(
    private val repository: FavoritesRepository,
    private val cache: FavoritesCache,
    private val owner: String,
) : ViewModel() {
    private val mutable = MutableStateFlow(FavoritesState())
    val state = mutable.asStateFlow()

    private var opened = false
    private var retryLoad: (() -> Unit)? = null

    fun retry() = retryLoad?.invoke() ?: refresh()

    private suspend fun savedList() = try {
        cache.get(owner)?.let { data -> withContext(Dispatchers.Default) { parseFavoriteSnapshot(data) } }
    } catch (_: SQLiteException) { null } catch (_: JSONException) { null }

    suspend fun preview(): List<Favorite> = if (state.value.loaded) state.value.items else savedList()?.second?.items.orEmpty()

    fun open(refreshOnReturn: Boolean = true) {
        if (opened) {
            if (!refreshOnReturn || state.value.failure != null) return
            load(state.value.options, append = false, background = true)
            return
        }
        opened = true
        load(state.value.options, append = false, restore = true)
    }

    suspend fun topic(id: String): Favorite? = repository.topic(id)

    fun refresh(options: ListingOptions = state.value.options) = load(options, append = false)

    fun more(all: Boolean = false) = load(state.value.options, append = true, all = all)

    fun change(action: FavoriteChange, finish: (Boolean) -> Unit) {
        if (state.value.updating || state.value.loading) {
            finish(false)
            return
        }
        retryLoad = null
        mutable.update { it.copy(updating = true) }
        viewModelScope.launch {
            val ok = try {
                repository.change(action)
                if (!state.value.loaded) {
                    try { cache.clear(owner) } catch (_: SQLiteException) { }
                }
                true
            } catch (error: FavoritesFailure) {
                mutable.update { it.copy(failure = error.failure) }
                false
            } finally {
                mutable.update { it.copy(updating = false) }
            }
            if (ok && state.value.loaded) refresh()
            finish(ok)
        }
    }

    private fun load(requested: ListingOptions, append: Boolean, all: Boolean = false, background: Boolean = false, restore: Boolean = false) {
        val old = state.value
        if (old.loading || old.updating) return
        if (append && old.next == null) return
        retryLoad = null
        mutable.value = old.copy(loading = true, background = background || restore, failure = null)
        viewModelScope.launch {
            val saved = if (restore) savedList() else null
            val options = saved?.first ?: requested
            if (saved != null) mutable.update {
                it.copy(background = true, loaded = true, cached = true, items = saved.second.items,
                    options = options, next = saved.second.next, displayed = saved.second.items.ordered(options))
            }
            try {
                val previous = state.value
                val automatic = background || saved != null
                val keep = if (automatic || append) previous.displayed.mapIndexed { i, item -> item.id to i }.toMap() else emptyMap()
                val seenUrls = mutableSetOf<HttpUrl>()
                val records = if (append) old.items.associateByTo(linkedMapOf(), Favorite::id) else linkedMapOf()
                var next: HttpUrl? = if (append) old.next else options.apply(favoritesUrl)
                while (next != null && seenUrls.size < 80 && seenUrls.add(next)) {
                    val page = repository.load(next)
                    val before = records.size
                    page.items.forEach { records[it.id] = it }
                    next = page.next?.takeUnless { it in seenUrls || (before > 0 && records.size == before) }
                    val more = next != null && seenUrls.size < 80 &&
                        (all || options.loadAll || (automatic && records.size < keep.size))
                    // Never replace a complete cached list with a partial refresh.
                    if (more && previous.loaded && !append) continue
                    val items = records.values.toList()
                    val ordered = items.ordered(options)
                    // Update badges and links immediately, without moving a row under the user's finger.
                    val displayed = if (keep.isEmpty()) ordered else ordered.sortedBy { keep[it.id] ?: Int.MAX_VALUE }
                    mutable.value = state.value.copy(
                        items = items, displayed = displayed, next = next, loaded = true,
                        cached = false, options = options,
                    )
                    if (!more) break
                }
                val result = state.value
                if (result.loaded && !result.cached) {
                    try {
                        val snapshot = withContext(Dispatchers.Default) {
                            favoriteSnapshot(owner, result.options, FavoritesPage(result.items, result.next))
                        }
                        cache.save(snapshot)
                    } catch (_: SQLiteException) { }
                }
            } catch (error: FavoritesFailure) {
                retryLoad = { load(options, append, all, background = background || saved != null) }
                mutable.update { it.copy(failure = error.failure) }
            } finally {
                mutable.update { it.copy(loading = false) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FavoritesScreen(
    model: FavoritesModel?,
    signIn: () -> Unit,
    open: (PageKey) -> Unit,
    openExternal: (String) -> Unit,
    openAttachments: (String) -> Unit,
    resume: (PageKey) -> Unit,
    share: (PageKey) -> Unit,
    openNotes: (String, String) -> Unit,
    openFavorite: (Favorite) -> Unit,
) {
    val tabs = LocalTabs.current
    if (model == null) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Войди в 4PDA, чтобы открыть сохранённые темы и подписки.")
            Button(onClick = signIn) { Text("Войти") }
        }
        return
    }
    val refreshOnReturn = LocalReading.current.refreshFavorites
    LaunchedEffect(model) { model.open(refreshOnReturn) }
    val state by model.state.collectAsStateWithLifecycle()
    var filterText by rememberSaveable(model) { mutableStateOf("") }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    var pinnedOnly by rememberSaveable { mutableStateOf(false) }
    var showOptions by rememberSaveable { mutableStateOf(false) }
    var subscribe by remember { mutableStateOf<Favorite?>(null) }
    var remove by remember { mutableStateOf<Favorite?>(null) }
    val busy = state.loading || state.updating
    Column(Modifier.fillMaxSize()) {
        state.failure?.let { error ->
            Failure(error, state.cached, model::retry) { openExternal(favoritesUrl.toString()) }
        }
        PullToRefreshBox(
            isRefreshing = state.updating || (state.loading && (!state.loaded || !state.background)), onRefresh = { model.refresh() },
            modifier = Modifier.fillMaxSize().semantics {
                customActions = listOf(CustomAccessibilityAction("Обновить") { model.refresh(); true })
            },
        ) {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        ListFilter("Поиск в избранном", filterText, { filterText = it })
                        FilterChip(unreadOnly, { unreadOnly = !unreadOnly }, { Text("Новые", style = MaterialTheme.typography.bodySmall) })
                        FilterChip(pinnedOnly, { pinnedOnly = !pinnedOnly }, { Text("Закреплённые", style = MaterialTheme.typography.bodySmall) })
                        IconButton(enabled = !busy, onClick = { showOptions = true }) {
                            Icon(painterResource(R.drawable.ic_filter), "Фильтры")
                        }
                    }
                }
                val ordered = state.displayed.filter { it.entry.matchesFilter(filterText) && (!unreadOnly || it.entry.unread) && (!pinnedOnly || it.pinned) }
                if (state.loaded && ordered.isEmpty() && !state.loading) {
                    item {
                        Text(
                            if (state.items.isEmpty()) "Тем в избранном нет" else "Нет тем с выбранными фильтрами",
                            Modifier.padding(20.dp),
                        )
                    }
                }
                items(ordered, key = Favorite::id) { item ->
                    var menu by remember { mutableStateOf(false) }
                    val description = item.entry.summary
                    val brief = description.substringAfterLast(" > ").substringAfterLast(" › ")
                    val summary = if (item.pinned) listOf("Закреплено", brief)
                        .filter(String::isNotBlank).joinToString(" · ") else brief
                    EntryRow(item.entry.copy(summary = summary), actions = {
                        TopicOverflow(item.entry.unread, menu, { menu = it }, enabled = !busy) {
                            if (description.isNotBlank()) DropdownMenuItem(
                                text = { Text(description, style = MaterialTheme.typography.bodySmall) },
                                onClick = {}, enabled = false,
                            )
                            if (item.entry.key.kind == PageKind.Topic) {
                                MenuAction("В новой вкладке", { menu = false }) { tabs.open(item.entry.key) }
                                MenuAction("Первое сообщение", { menu = false }) { open(item.entry.key) }
                                MenuAction("Продолжить чтение", { menu = false }) { resume(item.entry.key) }
                            }
                            MenuAction("Поделиться ссылкой", { menu = false }) { share(item.entry.key) }
                            item.firstUnread?.let { target -> MenuAction("Новое сообщение", { menu = false }) { open(target) } }
                            item.last?.let { target -> MenuAction("Последнее сообщение", { menu = false }) { open(target) } }
                            item.forum?.let { target -> MenuAction("Открыть раздел", { menu = false }) { open(target) } }
                            topicId(item.entry.key.url)?.let { topic ->
                                MenuAction("Вложения", { menu = false }) { openAttachments(topic) }
                                MenuAction("Заметки темы", { menu = false }) { openNotes(topic, item.entry.title) }
                                MenuAction("Подписка", { menu = false }) { subscribe = item }
                            }
                            MenuAction(if (item.pinned) "Открепить" else "Закрепить", { menu = false }) {
                                model.change(FavoriteChange.Pin(item)) {}
                            }
                            MenuAction("Удалить из избранного", { menu = false }) { remove = item }
                        }
                    }) { openFavorite(item) }
                }
                if (state.next != null) item {
                    FlowRow(Modifier.padding(12.dp)) {
                        TextButton(enabled = !busy, onClick = { model.more() }) { Text("Следующие") }
                        TextButton(enabled = !busy, onClick = { model.more(all = true) }) { Text("Загрузить все") }
                    }
                }
            }
        }
    }
    if (showOptions) ListingOptionsDialog(state.options, { showOptions = false }, favorites = true) {
        showOptions = false
        model.refresh(it)
    }
    subscribe?.let { favorite ->
        SubscriptionDialog("Подписка на тему", favorite.subscription, { subscribe = null }) {
            subscribe = null
            val topic = requireNotNull(topicId(favorite.entry.key.url))
            model.change(FavoriteChange.Subscribe(topic, it)) {}
        }
    }
    remove?.let { favorite ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("Убрать из избранного?") },
            text = { Text(favorite.entry.title) },
            confirmButton = {
                TextButton(onClick = {
                    remove = null
                    model.change(FavoriteChange.Remove(favorite)) {}
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Отмена") } },
        )
    }
}

@Composable
internal fun MenuAction(label: String, close: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, onClick = { close(); action() })
}

@Composable
internal fun SubscriptionDialog(title: String, current: Subscription?, close: () -> Unit, select: (Subscription) -> Unit) {
    var selected by remember { mutableStateOf(current ?: Subscription.None) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column {
                Subscription.entries.forEach { option ->
                    Row {
                        RadioButton(selected == option, onClick = { selected = option })
                        TextButton(onClick = { selected = option }) { Text(option.label) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { select(selected) }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = close) { Text("Отмена") } },
    )
}

@Composable
internal fun ListingOptionsDialog(initial: ListingOptions, close: () -> Unit, favorites: Boolean = false, apply: (ListingOptions) -> Unit) {
    var options by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Фильтры и сортировка") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OptionMenu("Сортировать", options.order.label, TopicOrder.entries, TopicOrder::label) {
                    options = options.copy(order = it)
                }
                OptionMenu("Период", periodName(options.days), listOf(1, 5, 7, 10, 15, 20, 25, 30, 60, 90, 100), ::periodName) {
                    options = options.copy(days = it)
                }
                OptionMenu("Темы", options.filter.label, TopicFilter.entries, TopicFilter::label) {
                    options = options.copy(filter = it)
                }
                FilterChip(options.ascending, { options = options.copy(ascending = !options.ascending) },
                    { Text("По возрастанию") })
                FilterChip(options.unreadFirst, { options = options.copy(unreadFirst = !options.unreadFirst) },
                    { Text("Непрочитанные сверху") })
                if (favorites) FilterChip(options.loadAll, { options = options.copy(loadAll = !options.loadAll) },
                    { Text("Загружать все страницы") })
            }
        },
        confirmButton = { TextButton(onClick = { apply(options) }) { Text("Применить") } },
        dismissButton = { TextButton(onClick = close) { Text("Отмена") } },
    )
}

private fun periodName(days: Int): String = when (days) {
    1 -> "Сегодня"
    100 -> "За всё время"
    else -> "$days дн."
}

@Composable
internal fun <T> OptionMenu(label: String, value: String, options: List<T>, name: (T) -> String, select: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        TextButton(onClick = { expanded = true }) { Text("$label · $value") }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                MenuAction(name(option), { expanded = false }) { select(option) }
            }
        }
    }
}

@Composable
internal fun TopicFavoriteDialog(
    topic: String,
    model: FavoritesModel,
    close: () -> Unit,
    apply: (FavoriteChange) -> Unit,
) {
    var item by remember(topic) { mutableStateOf<Favorite?>(null) }
    var loading by remember(topic) { mutableStateOf(true) }
    var failure by remember(topic) { mutableStateOf(false) }
    var retry by remember(topic) { mutableIntStateOf(0) }
    var changeSubscription by remember(topic) { mutableStateOf(false) }
    var confirmRemove by remember(topic) { mutableStateOf(false) }
    LaunchedEffect(topic, retry) {
        loading = true
        failure = false
        try { item = model.topic(topic) } catch (_: FavoritesFailure) { failure = true }
        loading = false
    }
    val existing = item
    when {
        loading || failure -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Избранное") },
            text = {
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else Text("Не удалось проверить эту тему в избранном")
            },
            confirmButton = { if (failure) TextButton(onClick = { retry++ }) { Text("Повторить") } },
            dismissButton = { TextButton(onClick = close) { Text("Закрыть") } },
        )
        existing == null || changeSubscription -> SubscriptionDialog(
            if (existing == null) "Добавить в избранное" else "Изменить подписку",
            existing?.subscription, close,
        ) { apply(FavoriteChange.Subscribe(topic, it)) }
        confirmRemove -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Убрать из избранного?") },
            text = { Text(existing.entry.title) },
            confirmButton = {
                TextButton(onClick = { apply(FavoriteChange.Remove(existing)) }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = close) { Text("Отмена") } },
        )
        else -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Тема в избранном") },
            text = {
                Column {
                    Text(existing.subscription?.label ?: "Подписка")
                    TextButton(onClick = { changeSubscription = true }) { Text("Изменить подписку") }
                    TextButton(onClick = { apply(FavoriteChange.Pin(existing)) }) {
                        Text(if (existing.pinned) "Открепить" else "Закрепить")
                    }
                    TextButton(onClick = { confirmRemove = true }) { Text("Удалить из избранного") }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text("Закрыть") } },
        )
    }
}

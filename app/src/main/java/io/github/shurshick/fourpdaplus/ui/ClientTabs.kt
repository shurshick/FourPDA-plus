package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.PageKey

internal class TabStores : ViewModel() {
    private val owners = mutableMapOf<Int, ViewModelStoreOwner>()
    fun owner(id: Int) = owners.getOrPut(id) {
        object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    }
    fun close(id: Int) { owners.remove(id)?.viewModelStore?.clear() }
    override fun onCleared() = owners.values.forEach { it.viewModelStore.clear() }
}

internal class ClientTabs(val count: Int, val show: () -> Unit, val open: (PageKey?) -> Unit,
    val label: (String) -> Unit, val otherTabs: Map<Int, String>, val select: (Int) -> Unit)

internal val LocalTabs = staticCompositionLocalOf<ClientTabs> { error("Missing tab host") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TabHost(content: @Composable (PageKey?) -> Unit) {
    val stores = viewModel<TabStores>()
    val saved = rememberSaveableStateHolder()
    var ids by rememberSaveable { mutableStateOf(listOf(1)) }
    var next by rememberSaveable { mutableIntStateOf(2) }
    var active by rememberSaveable { mutableIntStateOf(1) }
    var picker by remember { mutableStateOf(false) }
    var titles by rememberSaveable { mutableStateOf(emptyMap<Int, String>()) }
    var pending by remember { mutableStateOf<PageKey?>(null) }
    val id = active
    val tabs = remember(id, ids, titles) {
        ClientTabs(ids.size, { picker = true }, { page ->
            pending = page
            active = next++
            ids = ids + active
            picker = false
        }, { title -> titles = titles + (id to title.take(160)) },
            ids.filter { it != id }.associateWith { titles[it] ?: "Вкладка $it" },
            { tab -> if (tab in ids) active = tab })
    }
    saved.SaveableStateProvider(id) {
        CompositionLocalProvider(LocalTabs provides tabs, LocalViewModelStoreOwner provides stores.owner(id)) {
            content(pending)
            LaunchedEffect(id) { pending = null }
        }
    }
    if (picker) ModalBottomSheet(onDismissRequest = { picker = false }, containerColor = MaterialTheme.colorScheme.surface) {
        SectionHeading("Вкладки", "Новая вкладка") { tabs.open(null) }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(ids, key = { it }) { tab ->
                val current = tab == active
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .semantics { selected = current }
                    .clickable { active = tab; picker = false }.padding(start = 16.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(titles[tab] ?: "Вкладка $tab", Modifier.weight(1f), maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    if (ids.size > 1) IconButton(onClick = {
                        val index = ids.indexOf(tab)
                        ids = ids - tab
                        if (current) active = ids[index.coerceAtMost(ids.lastIndex)]
                        titles = titles - tab
                        saved.removeState(tab)
                        stores.close(tab)
                    }) { Icon(painterResource(R.drawable.ic_close), "Закрыть вкладку $tab") }
                }
            }
        }
        TextButton(onClick = { picker = false }, modifier = Modifier.fillMaxWidth()) { Text("Готово") }
    }
}

@Composable
internal fun TabButton() {
    val tabs = LocalTabs.current
    IconButton(onClick = tabs.show) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_tabs), "Вкладки")
            Text(tabs.count.toString(), style = MaterialTheme.typography.labelSmall)
        }
    }
}

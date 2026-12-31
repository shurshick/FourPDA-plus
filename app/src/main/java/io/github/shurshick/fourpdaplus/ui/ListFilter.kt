package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.shurshick.fourpdaplus.R

@Composable
internal fun ListFilter(
    label: String,
    value: String,
    change: (String) -> Unit,
    searchSite: ((String) -> Unit)? = null,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    if (expanded || value.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            SearchField(label, value, close = { expanded = false }, change = change)
            if (searchSite != null) TextButton(
                enabled = value.isNotBlank(), onClick = { searchSite(value.trim()) }, modifier = Modifier.align(Alignment.End),
            ) { Text("Искать на всём сайте") }
        }
    } else IconButton(onClick = { expanded = true }) {
        Icon(painterResource(R.drawable.ic_search), label)
    }
}

@Composable
internal fun SearchField(label: String, value: String, close: (() -> Unit)? = null, limit: Int = 160, change: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(value, { change(it.take(limit)) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = if (close == null) 12.dp else 0.dp, vertical = 4.dp),
        singleLine = true, placeholder = { Text(label) }, shape = MaterialTheme.shapes.medium,
        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
            unfocusedContainerColor = colors.surfaceContainer, focusedContainerColor = colors.surfaceContainer),
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null, Modifier.size(20.dp)) },
        trailingIcon = if (value.isEmpty() && close == null) null else ({
            IconButton(onClick = { change(""); close?.invoke() }) {
                Icon(painterResource(R.drawable.ic_close), if (close == null) "Очистить поиск" else "Закрыть фильтр")
            }
        }))
}

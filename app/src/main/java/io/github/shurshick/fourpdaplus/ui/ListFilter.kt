package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
    var expanded by remember { mutableStateOf(false) }
    if (expanded || value.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            OutlinedTextField(
                value, { change(it.take(160)) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(label) },
                trailingIcon = {
                    IconButton(onClick = { change(""); expanded = false }) {
                        Icon(painterResource(R.drawable.ic_close), "Закрыть фильтр")
                    }
                },
            )
            if (searchSite != null) TextButton(
                enabled = value.isNotBlank(), onClick = { searchSite(value.trim()) }, modifier = Modifier.align(Alignment.End),
            ) { Text("Искать на всём сайте") }
        }
    } else IconButton(onClick = { expanded = true }) {
        Icon(painterResource(R.drawable.ic_search), label)
    }
}

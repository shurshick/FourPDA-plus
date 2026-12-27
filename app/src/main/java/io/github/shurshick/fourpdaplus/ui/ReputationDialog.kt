package io.github.shurshick.fourpdaplus.ui

import androidx.compose.ui.unit.dp

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import io.github.shurshick.fourpdaplus.data.ReputationAction
import io.github.shurshick.fourpdaplus.data.ReputationForm
import kotlinx.coroutines.launch

@Composable
internal fun ReputationDialog(model: PageViewModel, action: ReputationAction, name: String, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var form by remember { mutableStateOf<ReputationForm?>(null) }
    var reason by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(model, action) {
        form = model.reputationForm(action)
        if (form == null) result = "4PDA не предоставил форму. Проверьте права и обновите тему."
    }
    val ready = form
    val encodingOk = charset("windows-1251").newEncoder().canEncode(reason)
    val verb = if (action.increase) "Повысить" else "Понизить"
    AlertDialog(
        onDismissRequest = { if (!sending) close() },
        title = { Text("$verb репутацию?") },
        text = {
            Column {
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    Initial(name)
                    Text(name, style = MaterialTheme.typography.titleMedium)
                }
                val message = result
                when {
                    message != null -> Text(message)
                    ready == null || sending -> LinearProgressIndicator()
                    else -> OutlinedTextField(
                        value = reason, onValueChange = { reason = it.take(ready.maxLength) },
                        shape = androidx.compose.material3.MaterialTheme.shapes.medium, colors = formColors(), label = { Text("Причина") }, maxLines = 5, isError = !encodingOk,
                        supportingText = { Text(if (encodingOk) "${reason.length} / ${ready.maxLength}" else "Замените неподдерживаемые символы") },
                    )
                }
            }
        },
        confirmButton = {
            if (result != null) TextButton(onClick = close) { Text("Закрыть") }
            else TextButton(enabled = ready != null && reason.isNotBlank() && encodingOk && !sending, onClick = {
                if (ready != null && !sending) {
                    sending = true
                    scope.launch {
                        try { result = model.submitReputation(ready, reason) } finally { sending = false }
                    }
                }
            }) { Text(verb) }
        },
        dismissButton = { if (result == null) TextButton(enabled = !sending, onClick = close) { Text("Отмена") } },
    )
}

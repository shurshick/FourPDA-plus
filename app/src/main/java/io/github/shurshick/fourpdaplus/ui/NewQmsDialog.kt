package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun NewQmsDialog(recipient: String, sending: Boolean, error: String?, send: (String, String) -> Unit, close: () -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!sending) close() },
        title = { Text("Новый диалог QMS · $recipient", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(255) }, Modifier.fillMaxWidth(), enabled = !sending,
                    label = { Text("Тема") }, singleLine = true)
                OutlinedTextField(message, { message = it.take(10_000) }, Modifier.fillMaxWidth(), enabled = !sending,
                    label = { Text("Сообщение") }, minLines = 2, maxLines = 5)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { send(title, message) }, enabled = !sending && title.isNotBlank() && message.isNotBlank()) {
                Text(if (sending) "Отправляем…" else "Отправить")
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !sending) { Text("Отмена") } },
    )
}

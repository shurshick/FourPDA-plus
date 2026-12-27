package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
internal fun NewQmsDialog(model: PageViewModel, state: PageState, recipient: String, sending: Boolean, error: String?, send: (String, String) -> Unit, close: () -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), model::selectMedia)
    AlertDialog(
        onDismissRequest = { if (!sending) close() },
        title = { Text("Новый диалог QMS · $recipient", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(255) }, Modifier.fillMaxWidth(), enabled = !sending,
                    label = { Text("Тема") }, singleLine = true)
                OutlinedTextField(message, { message = it.take(10_000) }, Modifier.fillMaxWidth(), enabled = !sending,
                    label = { Text("Сообщение") }, minLines = 2, maxLines = 5)
                for (file in state.media) FileRow(file, if (sending) null else ({ model.removeMedia(file.uri) }))
                val status = state.mediaStatus
                if (status == null) TextButton(enabled = !sending, onClick = { picker.launch(arrayOf("*/*")) }) {
                    Text("Прикрепить файлы")
                } else TextButton(onClick = model::cancelMedia) { Text(status + " · Отмена") }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { send(title, message) }, enabled = !sending && title.isNotBlank() && message.isNotBlank()) {
                Text(if (sending) "Отправляем…" else if (state.media.isEmpty()) "Отправить" else "Отправить с файлами")
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !sending) { Text("Отмена") } },
    )
}

package io.github.shurshick.fourpdaplus.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.shurshick.fourpdaplus.R

@Composable
internal fun Initial(name: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.size(36.dp).background(colors.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = colors.onPrimaryContainer, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun NewQmsDialog(model: PageViewModel, state: PageState, recipient: String, sending: Boolean, error: String?, send: (String, String) -> Unit, close: () -> Unit) {
    val title = rememberTextFieldState()
    val message = rememberTextFieldState()
    val colors = MaterialTheme.colorScheme
    var discard by rememberSaveable { mutableStateOf(false) }
    fun back() {
        if (sending) return
        if (message.text.isEmpty() && title.text.isEmpty() && state.media.isEmpty()) close() else discard = true
    }
    WritingScreen(::back) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(enabled = !sending, onClick = ::back) { Icon(painterResource(R.drawable.ic_back), "Отмена") }
            Initial(recipient)
            Column(Modifier.padding(horizontal = 10.dp)) {
                Text(recipient, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Новый диалог", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            BasicTextField(title, inputTransformation = InputTransformation.maxLengthTrim(255),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Тема" }, enabled = !sending,
                lineLimits = TextFieldLineLimits.SingleLine, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary), decorator = { input ->
                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                        if (title.text.isEmpty()) Text("Тема", color = colors.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
                        input()
                    }
                })
            HorizontalDivider(color = colors.outlineVariant)
            BasicTextField(message, inputTransformation = InputTransformation.maxLengthTrim(10_000),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Сообщение" }.weight(1f),
                enabled = !sending, textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary), decorator = { input ->
                    Box(Modifier.fillMaxSize().padding(vertical = 10.dp)) {
                        if (message.text.isEmpty()) Text("Сообщение", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                        input()
                    }
                })
        }
        QmsFiles(model, state, sending, error)
        Row(Modifier.fillMaxWidth().background(colors.surfaceContainerLow).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { AttachMedia(model, !sending, state.media.size) }
            if (message.text.length >= 9000) Text(message.text.length.toString() + " / 10000", style = MaterialTheme.typography.labelMedium)
            FilledIconButton(onClick = { send(title.text.toString(), message.text.toString()) }, enabled = !sending && !state.loading && title.text.isNotBlank() && message.text.isNotBlank()) {
                Icon(painterResource(R.drawable.ic_send), if (sending) "Отправляем…" else if (state.media.isEmpty()) "Отправить" else "Отправить с файлами")
            }
        }
        if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("Удалить черновик?") },
            confirmButton = { TextButton(onClick = close) { Text("Удалить", color = colors.error) } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Продолжить") } })
    }
}

@Composable
internal fun AttachMedia(model: PageViewModel, enabled: Boolean, count: Int? = null) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), model::selectMedia)
    val pick = { picker.launch(arrayOf("*/*")) }
    if (count == null) IconButton(enabled = enabled, onClick = pick) {
        Icon(painterResource(R.drawable.ic_attachment), "Прикрепить файлы")
    } else TextButton(enabled = enabled, onClick = pick, modifier = Modifier.semantics { contentDescription = "Прикрепить файлы" }) {
        Icon(painterResource(R.drawable.ic_attachment), null)
        Text(if (count == 0) "Вложения" else "Вложений: $count", Modifier.padding(start = 6.dp))
    }
}

@Composable
internal fun WritingScreen(onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val light = MaterialTheme.colorScheme.surface.luminance() > .5f
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                val bars = WindowCompat.getInsetsController(window, view)
                bars.isAppearanceLightStatusBars = light
                bars.isAppearanceLightNavigationBars = light
            }
        }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().wrapContentWidth().widthIn(max = 720.dp).fillMaxHeight()) {
                content()
            }
        }
    }
}

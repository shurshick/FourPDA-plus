package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.shurshick.fourpdaplus.R

@Composable
internal fun ReaderBar(
    title: String,
    back: () -> Unit,
    subtitle: String? = null,
    contact: io.github.shurshick.fourpdaplus.data.Entry? = null,
    actions: @Composable RowScope.() -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = back) { Icon(painterResource(R.drawable.ic_back), "Назад") }
                if (contact != null) Box(Modifier.padding(end = 8.dp)) {
                    Initial(contact.title)
                    if (contact.image != null && LocalReading.current.images)
                        coil3.compose.AsyncImage(contact.image, null, Modifier.size(36.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                }
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    Text(
                        title, Modifier.semantics { heading() },
                        maxLines = if (subtitle == null) 2 else 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    )
                    if (subtitle != null) Text(
                        subtitle, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .85f),
                    )
                }
                actions()
            }
        }
    }
}

@Composable
internal fun ReaderFindBar(
    query: TextFieldState,
    matches: Pair<Int, Int>?,
    findNext: (Boolean) -> Unit,
    close: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        ReaderInput(
            query, "Найти на странице", Modifier.weight(1f).focusRequester(focus), enabled = true, singleLine = true,
        )
        matches?.let { (current, total) ->
            Text(if (total == 0) "Нет" else "$current/$total",
                Modifier.padding(start = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val canMove = (matches?.second ?: 0) > 1
        IconButton(onClick = { findNext(false) }, enabled = canMove) {
            Icon(painterResource(R.drawable.ic_chevron_right), "Предыдущее совпадение", Modifier.rotate(180f))
        }
        IconButton(onClick = { findNext(true) }, enabled = canMove) {
            Icon(painterResource(R.drawable.ic_chevron_right), "Следующее совпадение")
        }
        IconButton(onClick = close) { Icon(painterResource(R.drawable.ic_close), "Закрыть поиск") }
    }
}

@Composable
internal fun QmsComposer(
    model: PageViewModel,
    state: PageState,
    draft: TextFieldState,
    sending: Boolean,
    loading: Boolean,
    error: String?,
    send: () -> Unit,
) {
    Surface(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge) {
        Column {
            QmsFiles(model, state, sending, error)
            val mediaMenu = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
            if (mediaMenu.value) MediaShortcuts(model, !sending)
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                Surface(Modifier.weight(1f), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        AttachMedia(model, !sending)
                        ReaderInput(draft, "Сообщение QMS", Modifier.weight(1f), enabled = !sending, limit = 10_000)
                        IconButton(onClick = { mediaMenu.value = !mediaMenu.value }, enabled = !sending) {
                            Icon(painterResource(R.drawable.ic_gallery), "Галерея и камера", Modifier.size(21.dp))
                        }
                    }
                }
                FilledIconButton(
                    onClick = send, enabled = !loading && !sending && (draft.text.isNotBlank() || state.media.isNotEmpty()),
                    modifier = Modifier.semantics { contentDescription = "Отправить" },
                ) { Icon(painterResource(R.drawable.ic_send), null) }
            }
        }
    }
}

@Composable
internal fun QmsFiles(model: PageViewModel, state: PageState, sending: Boolean, error: String?) {
    if (sending) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.media.isNotEmpty()) androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 102.dp)) {
        for (file in state.media) item(key = file.uri.toString()) {
            FileRow(file, if (sending) null else ({ model.removeMedia(file.uri) }))
        }
    }
    state.mediaStatus?.let { status ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(status, Modifier.weight(1f).padding(start = 12.dp))
            androidx.compose.material3.TextButton(onClick = model::cancelMedia) { Text("Отмена") }
        }
    }
    error?.let {
        Text(
            it, Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ReaderInput(
    state: TextFieldState,
    label: String,
    modifier: Modifier,
    enabled: Boolean,
    singleLine: Boolean = false,
    limit: Int = 255,
) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        state = state,
        inputTransformation = InputTransformation.maxLengthTrim(limit),
        modifier = modifier.semantics { contentDescription = label },
        enabled = enabled,
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        decorator = { field ->
            Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
                Box(
                    Modifier.heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (state.text.isEmpty()) Text(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    field()
                }
            }
        },
    )
}

@Composable
internal fun HeaderChip(title: String, icon: Int, active: Boolean = false, onClick: () -> Unit) {
    val ink = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Box(Modifier.heightIn(min = 42.dp).widthIn(max = 180.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) {
        Row(Modifier
            .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(15.dp), tint = ink)
            Text(title, color = ink, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

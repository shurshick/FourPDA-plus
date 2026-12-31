package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.shurshick.fourpdaplus.data.ProfileForm
import io.github.shurshick.fourpdaplus.data.profileLabels

internal enum class CommunityKind { Profile, Comment, Like }

internal data class CommunityEditor(
    val kind: CommunityKind,
    val id: String = "0",
    val author: String = "",
    val text: String = "",
    val profile: ProfileForm? = null,
    val fields: Map<String, String> = emptyMap(),
    val confirm: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
) {
    val valid get() = when (kind) {
        CommunityKind.Profile -> profile != null && fields != profile.values
        CommunityKind.Comment -> text.isNotBlank() && (author.isEmpty() || text.trim() != "$author,")
        CommunityKind.Like -> true
    }
}

@Composable
internal fun CommunityDialog(edit: CommunityEditor, model: PageViewModel) {
    val confirmComment = LocalReading.current.confirmComment
    val profile = edit.kind == CommunityKind.Profile
    val like = edit.kind == CommunityKind.Like
    val close = { model.changeCommunity(null) }
    val verb = when (edit.kind) {
        CommunityKind.Profile -> "Сохранить"
        CommunityKind.Comment -> "Опубликовать"
        CommunityKind.Like -> "Нравится"
    }
    val title = when {
        profile -> "Изменить профиль"
        like -> if (edit.id == "0") "Оценить статью?" else "Оценить комментарий?"
        edit.author.isNotEmpty() -> "Ответ для ${edit.author}"
        else -> "Новый комментарий"
    }
    if (edit.confirm || like) {
        val cancel = { if (like) close() else model.changeCommunity(edit.copy(confirm = false)) }
        AlertDialog(onDismissRequest = cancel, title = { Text(if (like) title else "$verb на 4PDA?") },
            text = {
                if (edit.busy) LinearProgressIndicator()
                else Text(edit.error ?: when {
                    like -> "Оценка будет отправлена от твоего имени."
                    profile -> edit.fields.filter { edit.profile?.values?.get(it.key) != it.value }.keys
                        .joinToString { profileLabels.getValue(it) }
                    else -> edit.text
                }, maxLines = 6, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            },
            confirmButton = {
                if (edit.confirm) TextButton(enabled = !edit.busy, onClick = model::submitCommunity) { Text(verb) }
            },
            dismissButton = { TextButton(enabled = !edit.busy, onClick = cancel) { Text(if (edit.error == null) "Отмена" else "Закрыть") } })
        return
    }
    var discard by remember { mutableStateOf(false) }
    val dismiss = { if (edit.valid) discard = true else close() }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.imePadding().padding(12.dp).widthIn(max = 540.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2)
                    TextButton(onClick = dismiss, enabled = !edit.busy || profile && edit.profile == null) { Text("Отмена") }
                }
                if (edit.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                edit.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!profile) item {
                        OutlinedTextField(edit.text, { model.changeCommunity(edit.copy(text = it, error = null)) },
                            Modifier.fillMaxWidth(), enabled = !edit.busy, minLines = 4, maxLines = 10,
                            placeholder = { Text("Текст комментария") }, colors = formColors(), shape = MaterialTheme.shapes.medium)
                    }
                    val form = edit.profile
                    if (form != null) for ((name, label) in profileLabels) {
                        val value = edit.fields[name] ?: continue
                        item(key = name) {
                            fun set(next: String) {
                                if (next.length <= (form.limits[name] ?: Int.MAX_VALUE))
                                    model.changeCommunity(edit.copy(fields = edit.fields + (name to next), error = null))
                            }
                            if (name == "gender") {
                                OptionMenu(label, form.options[value].orEmpty(), form.options.keys.toList(), form.options::getValue, ::set)
                            } else {
                                val multi = name == "signature" || name == "about"
                                OutlinedTextField(value, ::set, Modifier.fillMaxWidth(), enabled = !edit.busy,
                                    label = { Text(label) }, colors = formColors(), shape = MaterialTheme.shapes.medium,
                                    singleLine = !multi, maxLines = if (multi) 6 else 1)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (profile && edit.profile == null) {
                    if (!edit.busy) TextButton(onClick = model::loadProfile) { Text("Повторить") }
                } else Button(onClick = {
                    model.changeCommunity(edit.copy(confirm = true, error = null))
                    if (edit.kind == CommunityKind.Comment && !confirmComment) model.submitCommunity()
                },
                    enabled = edit.valid && !edit.busy, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                    Text(verb)
                }
            }
        }
    }
    if (discard) {
        AlertDialog(onDismissRequest = { discard = false }, title = { Text("Закрыть без сохранения?") },
            confirmButton = { TextButton(onClick = close) { Text("Закрыть") } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Продолжить") } })
    }
}

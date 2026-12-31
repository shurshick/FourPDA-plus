package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.ForumProfile
import io.github.shurshick.fourpdaplus.data.ProfileField
import io.github.shurshick.fourpdaplus.data.ProfileLink

@Composable
internal fun ProfileScreen(
    profile: ForumProfile,
    edit: (() -> Unit)?,
    onQms: () -> Unit,
    onReputation: () -> Unit,
    onPosts: () -> Unit,
    onTopics: () -> Unit,
    onLink: (String) -> Unit,
    browser: () -> Unit,
    share: () -> Unit,
) {
    var menu by rememberSaveable(profile.name) { mutableStateOf(false) }
    val reputation = profile.forumStats.firstOrNull { it.label.startsWith("Репутац") }
    val themes = profile.forumStats.firstOrNull { it.label.startsWith("Тем") }
    val posts = profile.forumStats.firstOrNull { it.label.startsWith("Пост") || it.label.startsWith("Сообщени") }
    LazyColumn {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProfileAvatar(profile)
                    Column(Modifier.weight(1f)) {
                        Text(profile.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                        val status = listOf(profile.rank, profile.title).filter(String::isNotBlank).distinct()
                        if (status.isNotEmpty()) Text(status.joinToString(" · "),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (edit != null) androidx.compose.material3.IconButton(onClick = edit) {
                        Icon(painterResource(R.drawable.ic_compose), "Редактировать профиль")
                    }
                    TopicOverflow(false, menu, { menu = it }, description = "Действия с профилем") {
                        if (edit != null) DropdownMenuItem(text = { Text("Изменить профиль") }, onClick = { menu = false; edit() })
                        DropdownMenuItem(text = { Text("Поделиться профилем") }, onClick = { menu = false; share() })
                        DropdownMenuItem(text = { Text("Открыть в браузере") }, onClick = { menu = false; browser() })
                    }
                }

                Surface(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    FlowRow(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        ProfileMetric("Репутация", reputation?.value, onReputation)
                        ProfileMetric("Темы", themes?.value, onTopics)
                        ProfileMetric("Сообщения", posts?.value, onPosts)
                    }
                }
                androidx.compose.material3.FilledTonalButton(onClick = onQms, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                    Icon(painterResource(R.drawable.ic_chat), null, Modifier.padding(end = 6.dp).size(18.dp))
                    Text("Написать в QMS")
                }
                profile.activity.forEach { FieldRow(it, onLink) }
            }
        }
        profile.about?.let { about ->
            item { ProfileBlock("О себе") {
                val linkLabels = about.links.map(ProfileLink::label).toSet()
                val bio = about.value.lines().filterNot { it.trim() in linkLabels }.joinToString("\n").trim()
                if (bio.isNotBlank()) Text(bio, style = MaterialTheme.typography.bodyMedium)
                ProfileLinks(about.links, onLink)
            } }
        }
        if (profile.personal.isNotEmpty()) item {
            ProfileBlock("Личные данные") { profile.personal.forEach { FieldRow(it, onLink) } }
        }
        val contacts = profile.contacts.filterNot { it.label.equals("QMS", ignoreCase = true) }
        if (contacts.isNotEmpty()) item {
            ProfileBlock("Контакты") { ProfileLinks(contacts, onLink) }
        }
        if (profile.devices.isNotEmpty()) item {
            ProfileBlock("Устройства") { profile.devices.forEach { FieldRow(it, onLink) } }
        }
        val extraStats = profile.forumStats - listOfNotNull(reputation, themes, posts).toSet()
        if (extraStats.isNotEmpty() || profile.siteStats.isNotEmpty()) item {
            ProfileBlock("Статистика") {
                extraStats.forEach { FieldRow(it, onLink) }
                if (profile.siteStats.isNotEmpty()) {
                    Text("Сайт", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    profile.siteStats.forEach { FieldRow(it, onLink) }
                }
            }
        }
        if (profile.awards.isNotEmpty()) item {
            ProfileBlock("Достижения") {
                profile.awards.forEach { award ->
                    Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (award.image != null) AsyncImage(award.image, null, Modifier.size(36.dp), contentScale = ContentScale.Fit)
                        Column(Modifier.weight(1f)) {
                            val label = if (award.count.isBlank() || award.count == "1") award.name else "${award.name} · ${award.count}"
                            if (award.link == null) Text(label, style = MaterialTheme.typography.titleMedium)
                            else TextButton(onClick = { onLink(award.link.url) }) { Text(label) }
                            listOf(award.description, award.date).filter(String::isNotBlank).forEach {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        if (profile.warnings.isNotEmpty()) item {
            ProfileBlock("Журнал предупреждений") { profile.warnings.forEach { FieldRow(it, onLink) } }
        }
        if (profile.notebook.isNotBlank()) item {
            ProfileBlock("Блокнот 4PDA") {
                Text(profile.notebook, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun ProfileAvatar(profile: ForumProfile) {
    Box(Modifier.size(56.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
        Surface(Modifier.matchParentSize(), color = MaterialTheme.colorScheme.primaryContainer) { }
        Text(profile.name.take(1).uppercase(), color = MaterialTheme.colorScheme.onPrimaryContainer,
            style = MaterialTheme.typography.headlineSmall)
        if (profile.avatar != null) AsyncImage(profile.avatar, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun ProfileMetric(label: String, value: String?, action: () -> Unit) {
    TextButton(onClick = action, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(6.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (!value.isNullOrBlank()) Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun ProfileBlock(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(title, Modifier.padding(top = 10.dp, bottom = 5.dp).semantics { heading() },
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Column(Modifier.padding(bottom = 9.dp)) { content() }
    }
}

@Composable
private fun FieldRow(field: ProfileField, onLink: (String) -> Unit) {
    val linkedValue = field.links.singleOrNull()?.takeIf { it.label == field.value }
    if (linkedValue != null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (field.label.isNotBlank()) Text(field.label, Modifier.widthIn(min = 108.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onLink(linkedValue.url) }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(linkedValue.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    } else {
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (field.label.isNotBlank()) Text(field.label, Modifier.widthIn(min = 108.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (field.value.isNotBlank()) Text(field.value, style = MaterialTheme.typography.bodyMedium)
        }
        ProfileLinks(field.links, onLink)
    }
}

@Composable
private fun ProfileLinks(links: List<ProfileLink>, onLink: (String) -> Unit) {
    if (links.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        links.forEach { link ->
            TextButton(onClick = { onLink(link.url) }) {
                Text(link.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

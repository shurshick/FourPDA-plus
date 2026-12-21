package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.shurshick.fourpdaplus.R
import coil3.compose.AsyncImage
import io.github.shurshick.fourpdaplus.data.Page
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.Site
import io.github.shurshick.fourpdaplus.data.reputationPage

@Composable
internal fun ReputationList(
    page: Page.Reputation,
    key: PageKey,
    open: (PageKey) -> Unit,
    refresh: () -> Unit,
    loading: Boolean,
) {
    val url = Site.link(key.url, key.url) ?: return
    val member = url.queryParameter("mid") ?: return
    val outgoing = url.queryParameter("mode") == "from"
    val oldest = url.queryParameter("order") == "asc"
    LazyColumn {
        item {
            Title(page.title)
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!outgoing, { if (outgoing) open(reputationPage(member, oldest = oldest)) }, { Text("Получена") })
                FilterChip(outgoing, { if (!outgoing) open(reputationPage(member, outgoing = true, oldest = oldest)) }, { Text("Выдана") })
                FilterChip(oldest, { open(reputationPage(member, outgoing, !oldest)) },
                    { Text(if (oldest) "Сначала старые" else "Сначала новые") })
                IconButton(onClick = refresh, enabled = !loading) {
                    Icon(painterResource(R.drawable.ic_refresh), "Обновить репутацию")
                }
            }
        }
        if (page.items.isEmpty()) item { Text("Записей нет", Modifier.padding(20.dp)) }
        items(page.items) { event ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (event.icon != null) AsyncImage(event.icon, event.iconDescription, Modifier.size(20.dp))
                    event.user?.let { entry -> TextButton(onClick = { open(entry.key) }) { Text(entry.title) } }
                    if (event.date.isNotBlank()) Text(event.date, style = MaterialTheme.typography.labelMedium)
                }
                if (event.reason.isNotBlank()) Text(event.reason, style = MaterialTheme.typography.bodyMedium)
                if (event.sourcePage != null) TextButton(onClick = { open(event.sourcePage) }) {
                    Text(event.source.ifBlank { "Перейти к источнику" })
                } else if (event.source.isNotBlank()) Text(event.source, style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
        page.pager?.let { pager -> item { PageNavigation(pager, open) } }
    }
}

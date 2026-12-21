package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.data.ForumPager
import io.github.shurshick.fourpdaplus.data.PageKey

@Composable
internal fun PageNavigation(pager: ForumPager, open: (PageKey) -> Unit) {
    var showJump by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(enabled = pager.previous != null, onClick = { pager.previous?.let(open) }) {
                    Icon(painterResource(R.drawable.ic_chevron_right), "Предыдущая страница", Modifier.rotate(180f))
                }
                TextButton(enabled = pager.step != null, onClick = { showJump = true }) {
                    Text(pager.count?.let { "${pager.page} из $it" } ?: "Страница ${pager.page}")
                }
                IconButton(enabled = pager.next != null, onClick = { pager.next?.let(open) }) {
                    Icon(painterResource(R.drawable.ic_chevron_right), "Следующая страница")
                }
            }
        }
    }
    if (showJump) {
        var number by remember { mutableStateOf(pager.page.toString()) }
        val key = number.toIntOrNull()?.let(pager::key)
        AlertDialog(
            onDismissRequest = { showJump = false },
            title = { Text("Перейти на страницу") },
            text = {
                Column {
                    OutlinedTextField(
                        value = number, onValueChange = { number = it.filter { char -> char in '0'..'9' }.take(7) },
                        label = { Text("Номер страницы") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    FlowRow {
                        TextButton(onClick = { showJump = false; open(pager.first) }) { Text("Первая") }
                        pager.last?.let { last ->
                            TextButton(onClick = { showJump = false; open(last) }) { Text("Последняя") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = key != null, onClick = { key?.let { showJump = false; open(it) } }) { Text("Перейти") }
            },
            dismissButton = { TextButton(onClick = { showJump = false }) { Text("Отмена") } },
        )
    }
}

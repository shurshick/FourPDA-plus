package io.github.shurshick.fourpdaplus.ui

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.shurshick.fourpdaplus.FourPdaApp
import io.github.shurshick.fourpdaplus.data.AlertSettings
import io.github.shurshick.fourpdaplus.data.AlertSource
import io.github.shurshick.fourpdaplus.data.ForumAccount
import io.github.shurshick.fourpdaplus.data.alertIntervals
import io.github.shurshick.fourpdaplus.data.alertFailures
import io.github.shurshick.fourpdaplus.data.alertOwner
import io.github.shurshick.fourpdaplus.data.alertTime
import io.github.shurshick.fourpdaplus.data.canPostForumAlerts
import io.github.shurshick.fourpdaplus.preferences
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun AlertSettingsScreen(app: FourPdaApp, account: ForumAccount?, signIn: () -> Unit) {
    val context = LocalContext.current
    val settings by app.alerts.settings.collectAsStateWithLifecycle(AlertSettings())
    val recent = remember(app, account?.id) {
        app.preferences.data.map { values ->
            values[alertTime]?.takeIf { values[alertOwner] == account?.id }
                ?.let { it to (values[alertFailures] ?: 0) }
        }
    }
    val lastCheck by recent.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(context.canPostForumAlerts()) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = context.canPostForumAlerts()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = context.canPostForumAlerts() }

    fun update(change: (AlertSettings) -> AlertSettings) {
        scope.launch {
            try {
                app.alerts.apply(change)
                error = null
            } catch (_: IOException) {
                error = "Не удалось сохранить настройки"
            }
        }
    }

    fun timePicker(current: Int, select: (Int) -> Unit) {
        TimePickerDialog(context, { _, hour, minute -> select(hour * 60 + minute) },
            current / 60, current % 60, true).show()
    }

    LazyColumn {
        item {
            AlertSwitch("Уведомлять о новых событиях", settings.enabled) { enabled ->
                update { it.copy(enabled = enabled) }
                if (enabled && Build.VERSION.SDK_INT >= 33 && !allowed) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (account == null) item {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Настройки сохранятся на устройстве. Проверка событий начнётся после входа в 4PDA.", Modifier.weight(1f))
                TextButton(onClick = signIn) { Text("Войти") }
            }
        } else if (!account.persisted) item {
            Text("После закрытия приложения для фоновой проверки нужен сохранённый вход",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        if (settings.enabled) item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (!allowed) Text("Уведомления заблокированы в настройках Android", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = {
                    app.alerts.channels()
                    val intent = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                    context.startActivity(intent)
                }) { Text("Каналы и звук в настройках Android") }
            }
        }
        item {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
                Text("События на форуме", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        AlertSource.entries.forEach { source ->
            item { AlertSwitch(source.title, source in settings.sources, enabled = settings.enabled) { checked ->
                update { it.copy(sources = if (checked) it.sources + source else it.sources - source) }
            } }
        }
        if (AlertSource.Favorites in settings.sources) item {
            AlertSwitch("Только закреплённые темы", settings.pinnedOnly, enabled = settings.enabled) { selected ->
                update { it.copy(pinnedOnly = selected) }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OptionMenu("Проверять каждые", "${settings.interval} мин", alertIntervals, { "$it мин" }) { value ->
                    update { it.copy(interval = value) }
                }
                Text("Android может отложить проверку для экономии батареи",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            AlertSwitch("Тихие часы", settings.quiet) { selected ->
                update { it.copy(quiet = selected) }
            }
            if (settings.quiet) FlowRow(Modifier.padding(horizontal = 12.dp)) {
                TextButton(onClick = { timePicker(settings.quietStart) { value -> update { it.copy(quietStart = value) } } }) {
                    Text("С ${minuteLabel(settings.quietStart)}")
                }
                TextButton(onClick = { timePicker(settings.quietEnd) { value -> update { it.copy(quietEnd = value) } } }) {
                    Text("До ${minuteLabel(settings.quietEnd)}")
                }
            }
        }
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                lastCheck?.let { (time, failed) ->
                    val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(time))
                    Text(if (failed == 0) "Последняя проверка · $date" else "Последняя проверка · $date · С ошибками",
                        style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(onClick = {
                    checking = true
                    scope.launch {
                        try {
                            val result = app.alerts.check()
                            error = if (result == null) "Нужна действующая сессия и хотя бы один источник событий" else null
                        } catch (_: IOException) {
                            error = "Не удалось сохранить результат проверки"
                        } finally { checking = false }
                    }
                }, enabled = settings.scheduled && account != null && !checking) {
                    Text(if (checking) "Проверяем…" else "Проверить сейчас")
                }
            }
        }
    }
}

@Composable
private fun AlertSwitch(title: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

private fun minuteLabel(value: Int) = String.format(Locale.ROOT, "%02d:%02d", value / 60, value % 60)

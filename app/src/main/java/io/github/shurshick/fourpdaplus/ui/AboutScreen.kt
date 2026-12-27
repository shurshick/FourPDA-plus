package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.shurshick.fourpdaplus.BuildConfig
import io.github.shurshick.fourpdaplus.data.ClientRelease
import io.github.shurshick.fourpdaplus.data.REPOSITORY_URL
import io.github.shurshick.fourpdaplus.data.checkRelease
import io.github.shurshick.fourpdaplus.data.versionOrder
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import io.github.shurshick.fourpdaplus.data.fetchApk
import io.github.shurshick.fourpdaplus.data.hasChecksum
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun AboutScreen(open: (String) -> Unit, rules: () -> Unit) {
    val version = BuildConfig.VERSION_NAME
    var checking by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(false) }
    var release by remember { mutableStateOf<ClientRelease?>(null) }
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(io.github.shurshick.fourpdaplus.R.drawable.ic_brand),
                    null, tint = MaterialTheme.colorScheme.primary)
                Text("FourPDA+ $version", style = MaterialTheme.typography.titleLarge)
            }
        }
        item { Text(if (version.endsWith("-dev")) "Предварительная сборка" else "Стабильная сборка", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        item {
            FilledTonalButton(enabled = !checking, onClick = {
                checking = true
                scope.launch {
                    release = checkRelease(version.endsWith("-dev"))
                    checked = true
                    checking = false
                }
            }) { Text(if (checking) "Проверяем…" else "Проверить обновления") }
        }
        if (checked && !checking) item {
            val available = release
            when {
                available == null -> Text("Не удалось проверить обновления. Открой список версий на GitHub.")
                requireNotNull(versionOrder(available.name)) <= requireNotNull(versionOrder(version)) ->
                    Text("Более свежей версии нет")
                else -> Column {
                    Text("Доступна версия "+available.name, style = MaterialTheme.typography.titleMedium)
                    Text(available.notes, style = MaterialTheme.typography.bodyMedium)
                    if (available.hasChecksum) ApkButton(available)
                    TextButton(onClick = { open(available.url) }) { Text("Скачать APK в браузере") }
                }
            }
        }
        item { TextButton(onClick = { open(REPOSITORY_URL+"/releases") }) { Text("Все версии на GitHub") } }
        item { HorizontalDivider() }
        item { Text("Частые вопросы", style = MaterialTheme.typography.titleMedium) }
        item { Hint("Как продолжить чтение?", "В настройках выберите «Открывать темы из избранного». В меню темы доступны переходы к началу и концу страницы.") }
        item { Hint("Как читать без сети?", "В меню страницы выберите «Сохранить страницу». Открыть HTML можно через «Сохранённые страницы» в настройках.") }
        item { Hint("Как открыть две темы?", "В меню ⋮ темы в списке выберите «В новой вкладке». Переключатель находится в шапке списка и в меню при чтении.") }
        item { Hint("Где черновики?", "Откройте ответ в той же теме. Текст QMS хранится в памяти до выхода из аккаунта или завершения приложения.") }
        item { TextButton(onClick = rules) { Text("Правила форума") } }
        item { TextButton(onClick = { open(REPOSITORY_URL) }) { Text("Исходный код и лицензия") } }
    }
}

@Composable
private fun Hint(question: String, answer: String) {
    Text(question, style = MaterialTheme.typography.titleSmall)
    Text(answer, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ApkButton(release: ClientRelease) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableIntStateOf(0) }
    var download by remember { mutableStateOf<Job?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var message by remember { mutableStateOf("") }
    val ready = file
    when {
        download != null -> {
            LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = { download?.cancel() }) { Text("Отменить загрузку · $progress%") }
        }
        ready == null -> Button(onClick = {
            message = ""
            progress = 0
            download = scope.launch {
                try {
                    file = release.fetchApk(context) { progress = it }
                    message = "Размер и SHA-256 совпали"
                } catch (_: IOException) {
                    message = "Не удалось скачать или проверить APK"
                } finally { download = null }
            }
        }) { Text("Скачать обновление") }
        else -> Button(onClick = {
            try {
                if (!ready.isFile) {
                    file = null
                    message = "Файл удалён. Скачайте обновление ещё раз."
                } else if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
                    message = "После разрешения установки нажмите «Установить» ещё раз."
                    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, ("package:" + context.packageName).toUri()))
                } else {
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".images", ready)
                    context.startActivity(Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
            } catch (_: android.content.ActivityNotFoundException) {
                message = "Установщик недоступен"
            } catch (_: SecurityException) {
                message = "Установка запрещена системой"
            }
        }) { Text("Установить") }
    }
    if (message.isNotEmpty()) Text(message)
}

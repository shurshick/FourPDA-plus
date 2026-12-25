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
        item { Text("FourPDA+ $version", style = MaterialTheme.typography.titleLarge) }
        item { Text(if (version.endsWith("-dev")) "Предварительная сборка" else "Стабильная сборка") }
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
                    Button(onClick = { open(available.url) }) { Text("Скачать APK в браузере") }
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

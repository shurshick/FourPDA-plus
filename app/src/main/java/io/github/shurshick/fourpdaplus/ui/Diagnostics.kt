package io.github.shurshick.fourpdaplus.ui

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.shurshick.fourpdaplus.data.FetchResult
import io.github.shurshick.fourpdaplus.data.NetworkTrace
import io.github.shurshick.fourpdaplus.data.PageKey
import okhttp3.HttpUrl.Companion.toHttpUrl
import io.github.shurshick.fourpdaplus.data.Site
import io.github.shurshick.fourpdaplus.data.SiteHttp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class Endpoint(val title: String, val url: String)
private val endpoints = listOf(
    Endpoint("Лента", Site.HOME),
    Endpoint("Тема POCO F8 Ultra", Site.HOME + "forum/index.php?showtopic=1116225"),
    Endpoint("Страница входа", Site.HOME + "forum/index.php?act=auth"),
)

internal data class Probe(val title: String, val lines: List<String>)
internal data class DiagnosticsState(
    val running: Boolean = false,
    val network: String = "",
    val results: List<Probe> = emptyList(),
)

internal class DiagnosticsModel : ViewModel() {

    private val mutableState = MutableStateFlow(DiagnosticsState())
    val state = mutableState.asStateFlow()

    fun run(network: String) {
        if (mutableState.value.running) return
        mutableState.value = DiagnosticsState(running = true, network = network)
        viewModelScope.launch {
            val http = SiteHttp()
            for (endpoint in endpoints) {
                val trace = NetworkTrace()
                val result = when (val response = http.get(endpoint.url, trace)) {
                    is FetchResult.Ok -> "HTML за ${response.page.millis} мс"
                    is FetchResult.Failed -> {
                        val failure = response.failure
                        "${failure.reason} · ${failure.httpCode ?: "без HTTP-кода"} · ${failure.millis} мс"
                    }
                }
                mutableState.update {
                    it.copy(results = it.results + Probe(endpoint.title, trace.lines() + result))
                }
            }
            mutableState.update { it.copy(running = false) }
        }
    }
}

@Composable
internal fun Diagnostics(
    model: DiagnosticsModel,
    openPage: (PageKey) -> Unit,
    openPocoFiles: () -> Unit,
    openExternal: (String) -> Unit,
) {
    val context = LocalContext.current
    val state by model.state.collectAsStateWithLifecycle()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {

            Text(
                "Запустите проверку и откройте те же страницы в браузере на той же сети. Повторите с VPN и сравните два отчёта.",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Button(enabled = !state.running, onClick = { model.run(network(context)) }) {
                    Text(if (state.running) "Проверяем…" else "Проверить сеть")
                }
                if (state.results.isNotEmpty()) {
                    TextButton(onClick = { share(context, state) }) { Text("Поделиться отчётом") }
                }
            }
        }
        items(endpoints, key = { it.title }) { endpoint ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(endpoint.title, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall)
                androidx.compose.foundation.layout.FlowRow {
                    TextButton(onClick = { openExternal(endpoint.url) }) { Text("В браузере") }
                    Site.destination(endpoint.url.toHttpUrl())?.let { key ->
                        TextButton(onClick = { openPage(key) }) { Text("В приложении") }
                        TextButton(onClick = openPocoFiles) { Text("Вложения") }
                    }
                }
                val probe = state.results.firstOrNull { it.title == endpoint.title }
                if (probe != null) SelectionContainer {
                    Text(probe.lines.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider(Modifier.padding(top = 8.dp))
            }
        }
    }
}

internal fun network(context: Context): String {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return "Нет активной сети"
    return listOfNotNull(
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) "VPN" else null,
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) "Wi-Fi" else null,
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) "Мобильная сеть" else null,
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) "Ethernet" else null,
    ).ifEmpty { listOf("Другая сеть") }.joinToString(" · ")
}

private fun share(context: Context, state: DiagnosticsState) {
    val report = buildString {
        appendLine(state.network)
        for (probe in state.results) {
            appendLine()
            appendLine(probe.title)
            probe.lines.forEach { appendLine(it) }
        }
    }
    shareNetworkReport(context, report)
}

internal fun shareNetworkReport(context: Context, report: String) {
    val header = "FourPDA+ · Android API ${Build.VERSION.SDK_INT}\n"
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, header + report)
    context.startActivity(Intent.createChooser(intent, "Отчёт FourPDA+"))
}

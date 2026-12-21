package io.github.shurshick.fourpdaplus.data

import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.Protocol
import okhttp3.Response
import kotlin.time.TimeSource

internal class NetworkTrace : EventListener() {
    private val started = TimeSource.Monotonic.markNow()
    private val events = mutableListOf<String>()

    @Synchronized
    private fun add(event: String) {
        if (events.size < 64) events.add("+${started.elapsedNow().inWholeMilliseconds} мс · $event")
    }

    @Synchronized
    fun lines(): List<String> = events.toList()

    fun rejectedHost(host: String) = add("Переход отклонён · $host")

    override fun cacheHit(call: Call, response: Response) = add("HTTP-кеш")
    override fun dnsStart(call: Call, domainName: String) = add("DNS $domainName")
    override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) =
        add("DNS готов · IPv4 ${inetAddressList.count { it is Inet4Address }}, IPv6 ${inetAddressList.count { it is Inet6Address }}")

    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) =
        add("TCP · ${family(inetSocketAddress)} · ${proxy.type()}")

    override fun connectEnd(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?) =
        add("Соединение готово · ${family(inetSocketAddress)} · $protocol")

    override fun connectFailed(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?, ioe: IOException) =
        add("Ошибка соединения · ${family(inetSocketAddress)} · ${ioe.javaClass.simpleName}")

    override fun secureConnectStart(call: Call) = add("TLS")
    override fun secureConnectEnd(call: Call, handshake: Handshake?) = add("TLS готов · ${handshake?.tlsVersion?.javaName.orEmpty()}")
    override fun requestHeadersEnd(call: Call, request: okhttp3.Request) = add("Запрос · ${request.url.host}")
    override fun responseHeadersStart(call: Call) = add("Начало ответа")
    override fun responseHeadersEnd(call: Call, response: Response) = add(
        "HTTP ${response.code} · ${response.protocol} · ${response.request.url.host}" +
            if (response.header("cf-mitigated").equals("challenge", ignoreCase = true)) " · проверка Cloudflare" else "",
    )
    override fun responseBodyEnd(call: Call, byteCount: Long) = add("Тело ответа · $byteCount байт")
    override fun callEnd(call: Call) = add("Завершено")
    override fun callFailed(call: Call, ioe: IOException) = add("Сбой · ${ioe.javaClass.simpleName}")

    private fun family(address: InetSocketAddress) = when (address.address) {
        is Inet4Address -> "IPv4"
        is Inet6Address -> "IPv6"
        else -> "адрес не определён"
    }
}

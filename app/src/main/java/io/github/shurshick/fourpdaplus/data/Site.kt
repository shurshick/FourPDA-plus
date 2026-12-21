package io.github.shurshick.fourpdaplus.data

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal const val SITE_USER_AGENT = "FourPDA+/0.2 (Android)"
private const val MAX_PAGE = 4L * 1024 * 1024

enum class PageKind { Feed, Article, Forum, Topic }

data class PageKey(val kind: PageKind, val url: String)

object Site {
    const val HOME = "https://4pda.to/"
    val allNews = PageKey(PageKind.Feed, HOME)

    fun allowed(url: HttpUrl): Boolean = url.isHttps && url.port == 443 &&
        url.host in setOf("4pda.to", "www.4pda.to") &&
        url.username.isEmpty() && url.password.isEmpty()

    fun link(base: String, value: String): HttpUrl? {
        if (value.isBlank()) return null
        val url = base.toHttpUrlOrNull()?.resolve(value) ?: return null
        return when {
            allowed(url) -> url
            url.host in setOf("4pda.ru", "www.4pda.ru", "4pda.to", "www.4pda.to") &&
                url.port == url.defaultPort() && url.username.isEmpty() && url.password.isEmpty() ->
                url.newBuilder().scheme("https").host("4pda.to").port(443).build()
            else -> null
        }
    }

    fun forum(id: String) = PageKey(PageKind.Forum, HOME + "forum/index.php?showforum=$id")

    fun destination(url: HttpUrl): PageKey? {
        val kind = when {
            !allowed(url) -> return null
            url.encodedPath.startsWith("/forum/") && url.queryParameter("showtopic")?.all(Char::isDigit) == true ->
                PageKind.Topic
            url.encodedPath.startsWith("/forum/") && url.queryParameter("showforum")?.all(Char::isDigit) == true ->
                PageKind.Forum
            Regex("""^/\d{4}/\d{1,2}/\d{1,2}/\d+/""").containsMatchIn(url.encodedPath) ->
                PageKind.Article
            else -> return null
        }
        return PageKey(kind, url.toString())
    }

    private fun HttpUrl.defaultPort() = if (isHttps) 443 else 80
}

enum class FailureReason { Challenge, Forbidden, Http, Dns, Tls, Timeout, Connection, Unexpected, Storage }

data class LoadFailure(val reason: FailureReason, val millis: Long, val httpCode: Int? = null)

data class HtmlPage(val url: String, val html: String, val millis: Long)

sealed interface FetchResult {
    data class Ok(val page: HtmlPage) : FetchResult
    data class Failed(val failure: LoadFailure) : FetchResult
}

internal fun siteConnection(): OkHttpClient = OkHttpClient.Builder()
    .eventListenerFactory { it.request().tag(NetworkTrace::class.java) ?: okhttp3.EventListener.NONE }
    .build()

internal fun pageClient(connection: OkHttpClient): OkHttpClient = connection.newBuilder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(8, TimeUnit.SECONDS)
    .callTimeout(12, TimeUnit.SECONDS)
    .followSslRedirects(false)
    .addNetworkInterceptor { chain ->
        if (!Site.allowed(chain.request().url)) throw IOException("Unexpected page origin")
        chain.proceed(chain.request())
    }.build()

internal class SiteHttp(private val client: OkHttpClient = pageClient(siteConnection())) {
    suspend fun get(url: String, trace: NetworkTrace? = null): FetchResult = suspendCancellableCoroutine { continuation ->
        val started = System.nanoTime()
        fun elapsed() = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        val request = Request.Builder()
            .url(url.toHttpUrl())
            .tag(NetworkTrace::class.java, trace)
            .header("User-Agent", SITE_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                val reason = when (e) {
                    is UnknownHostException -> FailureReason.Dns
                    is SSLException -> FailureReason.Tls
                    is SocketTimeoutException, is java.io.InterruptedIOException -> FailureReason.Timeout
                    else -> FailureReason.Connection
                }
                continuation.resume(FetchResult.Failed(LoadFailure(reason, elapsed())))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        val reason = when {
                            response.header("cf-mitigated").equals("challenge", ignoreCase = true) ->
                                FailureReason.Challenge
                            response.code == 403 -> FailureReason.Forbidden
                            !response.isSuccessful -> FailureReason.Http
                            response.body.contentType()?.subtype !in setOf("html", "xhtml+xml") ->
                                FailureReason.Unexpected
                            response.body.source().request(MAX_PAGE + 1) -> FailureReason.Unexpected
                            else -> null
                        }
                        continuation.resume(
                            if (reason == null) {
                                FetchResult.Ok(HtmlPage(response.request.url.toString(), response.body.string(), elapsed()))
                            } else {
                                FetchResult.Failed(LoadFailure(reason, elapsed(), response.code))
                            },
                        )
                    } catch (e: IOException) {
                        onFailure(call, e)
                    }
                }
            }
        })
    }
}

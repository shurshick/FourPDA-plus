package io.github.shurshick.fourpdaplus.data

import java.io.IOException
import java.io.UncheckedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.Request
import okhttp3.Response

internal const val SITE_USER_AGENT = "FourPDA+/0.7 (Android)"
private const val MAX_PAGE = 4L * 1024 * 1024

enum class PageKind { Feed, Article, Forum, Topic, Profile, Rules, Writers, Mentions, Leaders, Reputation, Qms, Favorites, Attachment, Devices, Device }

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

    fun profile(id: String) = PageKey(PageKind.Profile, HOME + "forum/index.php?showuser=$id")

    internal val mentions get() = mentionsAt(0)
    internal val leaders get() = PageKey(PageKind.Leaders,
        forumHome.newBuilder().addQueryParameter("act", "Stats").addQueryParameter("CODE", "leaders").build().toString())

    fun destination(url: HttpUrl): PageKey? {
        val kind = when {
            !allowed(url) -> return null
            (url.encodedPath in setOf("/", "/news/") || Regex("^/page/[0-9]+/?$").matches(url.encodedPath)) &&
                url.queryParameterNames == setOf("s") && !url.queryParameter("s").isNullOrBlank() -> PageKind.Feed
            url.encodedPath.startsWith("/devdb/") -> return deviceDestination(url)
            Regex("""^/(?:reviews|articles|games|software|tag)(?:/[a-zA-Z0-9_-]+)*/?$""").matches(url.encodedPath) -> PageKind.Feed
            url.encodedPath.startsWith("/forum/dl/post/") &&
                attachmentLink(url.toString(), url.toString(), "") != null -> PageKind.Attachment
            url.encodedPath == forumHome.encodedPath && url.queryParameter("act").equals("fav", true) &&
                url.queryParameter("type") in setOf(null, "topics") && url.queryParameter("tact") == null -> PageKind.Favorites
            url.encodedPath == forumHome.encodedPath && url.queryParameter("act").equals("qms", true) -> PageKind.Qms
            url.encodedPath == forumHome.encodedPath && url.queryParameter("act").equals("mentions", true) -> PageKind.Mentions
            url.encodedPath == forumHome.encodedPath && url.queryParameter("act").equals("stats", true) &&
                url.queryParameter("CODE").equals("leaders", true) -> PageKind.Leaders
            url.encodedPath == forumHome.encodedPath && url.queryParameter("act").equals("rep", true) &&
                (url.queryParameter("view").equals("history", true) || url.queryParameter("type").equals("history", true)) &&
                url.queryParameter("mid")?.toLongOrNull()?.let { it > 0 } == true -> PageKind.Reputation
            url.encodedPath == forumHome.encodedPath && url.queryParameter("act").equals("boardrules", true) -> PageKind.Rules
            url.encodedPath == forumHome.encodedPath && url.queryParameter("act").equals("stats", true) &&
                url.queryParameter("CODE").equals("who", true) && url.queryParameter("t")?.toLongOrNull() != null -> PageKind.Writers
            url.encodedPath == forumHome.encodedPath && url.queryParameter("showuser")?.toLongOrNull()?.let { it > 0 } == true ->
                PageKind.Profile
            url.encodedPath.startsWith("/forum/") && url.queryParameter("showtopic")?.toLongOrNull()?.let { it > 0 } == true ->
                PageKind.Topic
            url.encodedPath.startsWith("/forum/") && url.queryParameter("showforum")?.toLongOrNull()?.let { it > 0 } == true ->
                PageKind.Forum
            Regex("""^/\d{4}/\d{1,2}/\d{1,2}/\d+/""").containsMatchIn(url.encodedPath) ->
                PageKind.Article
            else -> return null
        }
        return when (kind) {
            PageKind.Qms -> qmsDestination(url)
            PageKind.Favorites -> PageKey(kind, favoritesUrl.toString())
            PageKind.Mentions -> mentionsAt(url.queryParameter("st")?.toIntOrNull() ?: 0)
            PageKind.Leaders -> leaders
            PageKind.Reputation -> reputationPage(
                requireNotNull(url.queryParameter("mid")),
                url.queryParameter("mode") == "from",
                url.queryParameter("order") == "asc",
                url.queryParameter("st")?.toIntOrNull() ?: 0,
            )
            else -> PageKey(kind, url.toString())
        }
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
    .followRedirects(true)
    .followSslRedirects(false)
    .addNetworkInterceptor { chain ->
        if (!Site.allowed(chain.request().url)) throw IOException("Unexpected page origin")
        chain.proceed(chain.request())
    }.build()

internal enum class VoteResult { Accepted, AlreadyVoted, Unknown }

internal fun parsePostVote(text: String, positive: Boolean): VoteResult =
    when (Regex("""ok:\s*([+-]?[01])""").matchEntire(text.trim())?.groupValues?.get(1)?.toInt()) {
        0 -> VoteResult.AlreadyVoted
        (if (positive) 1 else -1) -> VoteResult.Accepted
        else -> VoteResult.Unknown
    }

internal class SiteHttp(private val client: OkHttpClient = pageClient(siteConnection())) {
    suspend fun get(url: String, trace: NetworkTrace? = null): FetchResult =
        exchange(Request.Builder().url(url.toHttpUrl()).tag(NetworkTrace::class.java, trace).build(), client)

    suspend fun vote(post: String, positive: Boolean): VoteResult {
        if (post.toLongOrNull()?.let { it > 0 } != true) return VoteResult.Unknown
        val url = forumHome.newBuilder().encodedPath("/forum/zka.php")
            .addQueryParameter("i", post).addQueryParameter("v", if (positive) "1" else "-1").build()
        val request = Request.Builder().url(url).header("Cache-Control", "no-store").build()
        val sender = client.newBuilder().retryOnConnectionFailure(false).followRedirects(false).build()
        return exchange(request, sender, { VoteResult.Unknown }, allowPlain = true) { response, _ ->
            if (response.body.source().request(512)) VoteResult.Unknown
            else parsePostVote(response.body.string(), positive)
        }
    }

    suspend fun desktopTopic(url: String): FetchResult {
        val target = Site.link(url, url)
        if (target == null || Site.destination(target)?.kind != PageKind.Topic) {
            return FetchResult.Failed(LoadFailure(FailureReason.Forbidden, 0))
        }
        // The forum's full layout sends signatures when the account has them enabled.
        val view = Cookie.Builder().name("deskver").value("1").hostOnlyDomain(target.host).path("/").secure().build()
        val cookies = client.cookieJar.loadForRequest(target).filterNot { it.name == view.name }
        val transport = client.newBuilder().cookieJar(ForumCookies(cookies + view)).build()
        return exchange(Request.Builder().url(target).build(), transport)
    }

    suspend fun attachments(topic: String): AttachmentListResult {
        val request = Request.Builder().url(attachmentIndex(topic)).build()
        val reader = client.newBuilder().callTimeout(30, TimeUnit.SECONDS).build()
        return exchange(request, reader, { AttachmentListResult.Failed(it) }) { reply, elapsed ->
            parseAttachments(reply.body.charStream(), reply.request.url.toString())?.let { AttachmentListResult.Ready(it) }
                ?: AttachmentListResult.Failed(LoadFailure(FailureReason.Unexpected, elapsed(), reply.code))
        }
    }

    suspend fun uploadQms(body: RequestBody, referer: String): FetchResult {
        val url = forumHome.newBuilder().addQueryParameter("act", "attach").build()
        val request = Request.Builder().url(url).header("Origin", Site.HOME.removeSuffix("/"))
            .header("Referer", referer).post(body).build()
        val sender = client.newBuilder().followRedirects(false).retryOnConnectionFailure(false)
            .callTimeout(5, TimeUnit.MINUTES).build()
        return exchange(request, sender, { FetchResult.Failed(it) }, allowPlain = true) { response, elapsed ->
            if (response.code != 200 || response.body.source().request(65537))
                FetchResult.Failed(LoadFailure(FailureReason.Unexpected, elapsed()))
            else FetchResult.Ok(HtmlPage(url.toString(), response.body.string(), elapsed()))
        }
    }

    // A redirect or a successful transport alone never confirms a write. Callers read back the affected object.
    internal suspend fun sendChange(target: HttpUrl, source: HttpUrl, body: RequestBody? = null): Boolean {
        if (!Site.allowed(target) || !Site.allowed(source)) return false
        val allowed = when (target.encodedPath) {
            "/pages/karma" -> body == null && target.queryParameter("v") == "1"
            "/wp-comments-post.php" -> body != null
            forumHome.encodedPath -> if (body != null) target.queryParameter("showuser") != null
                else target.queryParameter("act") == "attach" && target.queryParameter("code") == "attach_upload_remove"
            else -> false
        }
        if (!allowed) return false
        val request = Request.Builder().url(target).header("Referer", source.toString())
            .header("Cache-Control", "no-store").apply {
                if (body != null) post(body).header("Origin", Site.HOME.removeSuffix("/"))
            }.build()
        // Some changes are GET requests. Even a 503 with Retry-After: 0 must not replay them.
        val sent = java.util.concurrent.atomic.AtomicBoolean()
        val once = client.newBuilder().retryOnConnectionFailure(false).followRedirects(false)
            .addNetworkInterceptor { chain ->
                if (!sent.compareAndSet(false, true)) throw IOException("Change already attempted")
                chain.proceed(chain.request())
            }.build()
        return exchange(request, once, { false }, allowPlain = true, change = true) { response, _ ->
            response.isSuccessful || (body != null && response.code in listOf(301, 302, 303) &&
                response.header("Location")?.let(target::resolve)?.let(Site::allowed) == true)
        }
    }

    suspend fun submit(url: String, body: RequestBody, referer: String): FetchResult {
        val target = url.toHttpUrl()
        if (!Site.allowed(target) || target.encodedPath != forumHome.encodedPath) {
            return FetchResult.Failed(LoadFailure(FailureReason.Forbidden, 0))
        }
        val request = Request.Builder().url(target).header("Origin", Site.HOME.removeSuffix("/"))
            .header("Referer", referer).post(body).build()
        val sender = client.newBuilder().followRedirects(false).retryOnConnectionFailure(false)
            .callTimeout(60, TimeUnit.SECONDS).build()
        val response = exchange(request, sender)
        return if (response is FetchResult.Ok && response.page.html.isEmpty()) get(response.page.url) else response
    }

    private suspend fun exchange(request: Request, transport: OkHttpClient): FetchResult =
        exchange(request, transport, { FetchResult.Failed(it) }) { response, elapsed ->
            when {
                response.code in listOf(301, 302, 303) -> {
                    val next = response.header("Location")?.let(request.url::resolve)
                    if (next != null && Site.allowed(next)) FetchResult.Ok(HtmlPage(next.toString(), "", elapsed()))
                    else FetchResult.Failed(LoadFailure(FailureReason.Unexpected, elapsed(), response.code))
                }
                response.body.source().request(MAX_PAGE + 1) ->
                    FetchResult.Failed(LoadFailure(FailureReason.Unexpected, elapsed(), response.code))
                else -> FetchResult.Ok(HtmlPage(response.request.url.toString(), response.body.string(), elapsed()))
            }
        }

    private suspend fun <T> exchange(
        request: Request,
        transport: OkHttpClient,
        failed: (LoadFailure) -> T,
        allowPlain: Boolean = false,
        change: Boolean = false,
        decode: (Response, () -> Long) -> T,
    ): T = suspendCancellableCoroutine { continuation ->
        val started = System.nanoTime()
        fun elapsed() = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        val call = transport.newCall(request.newBuilder()
            .header("User-Agent", SITE_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                val reason = when (e) {
                    is AttachmentIndexTooLarge -> FailureReason.Unexpected
                    is UnknownHostException -> FailureReason.Dns
                    is SSLException -> FailureReason.Tls
                    is SocketTimeoutException, is java.io.InterruptedIOException -> FailureReason.Timeout
                    else -> FailureReason.Connection
                }
                continuation.resume(failed(LoadFailure(reason, elapsed())))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        val reason = when {
                            request.method == "POST" && response.code in listOf(301, 302, 303) -> null
                            response.header("cf-mitigated").equals("challenge", ignoreCase = true) ->
                                FailureReason.Challenge
                            response.code == 403 -> FailureReason.Forbidden
                            !response.isSuccessful -> FailureReason.Http
                            change -> null
                            allowPlain && response.body.contentType()?.subtype == "plain" -> null
                            response.body.contentType()?.subtype !in setOf("html", "xhtml+xml") ->
                                FailureReason.Unexpected

                            else -> null
                        }
                        continuation.resume(if (reason == null) decode(response, ::elapsed)
                            else failed(LoadFailure(reason, elapsed(), response.code)))
                    } catch (e: UncheckedIOException) {
                        onFailure(call, e.cause ?: IOException(e))
                    } catch (e: IOException) {
                        onFailure(call, e)
                    }
                }
            }
        })
    }
}

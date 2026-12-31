package io.github.shurshick.fourpdaplus.data

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.charset.Charset
import java.security.GeneralSecurityException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

internal enum class AuthProblem { Challenge, Dns, Timeout, Connection, Tls, Page, Captcha, Denied, Storage }
internal class AuthFailure(val problem: AuthProblem, val status: Int? = null) : IOException(problem.name)

internal class LoginForm(
    val post: HttpUrl,
    val image: HttpUrl,
    val hidden: Map<String, String>,
    val charset: Charset,
    val rememberValue: String?,
) {
    fun body(login: String, password: String, digits: String, remember: Boolean): FormBody =
        FormBody.Builder(charset).apply {
            hidden.forEach { (name, value) -> add(name, value) }
            add("login", login.trim())
            add("password", password)
            add("captcha", digits)
            add("return", forumHome.toString())
            if (remember && rememberValue != null) add("remember", rememberValue)
        }.build()
}

internal class LoginChallenge(
    val form: LoginForm,
    val image: ByteArray,
    val http: OkHttpClient,
    val cookies: ForumCookies,
    val page: HttpUrl,
)

internal data class ForumIdentity(val id: String, val name: String, val logout: HttpUrl)
internal data class ForumAccount(
    val id: String,
    val name: String,
    val http: OkHttpClient,
    val cookies: ForumCookies,
    val persisted: Boolean,
)

internal class ForumAuth(private val connection: OkHttpClient, private val store: AccountStore) {
    private val lock = Mutex()
    private var restored = false
    private val current = MutableStateFlow<ForumAccount?>(null)
    val account = current.asStateFlow()

    suspend fun restore() = lock.withLock {
        if (restored) return@withLock
        val saved = withContext(Dispatchers.IO) { store.read() }
        val jar = saved?.let { ForumCookies(it.cookies) }
        if (saved != null && jar?.memberId() == saved.id) {
            current.value = ForumAccount(saved.id, saved.name, client(jar), jar, persisted = true)
        }
        restored = true
    }

    suspend fun challenge(): LoginChallenge = withTimeoutOrNull(20_000) {
        withContext(Dispatchers.Default) { loadChallenge() }
    } ?: throw AuthFailure(AuthProblem.Timeout)

    private suspend fun loadChallenge(): LoginChallenge {
        val jar = ForumCookies()
        val client = client(jar)
        val first = page(client, Request.Builder().url(forumLogin).build())
        val initial = Jsoup.parse(first.text(), first.url.toString())
        val formLink = if (initial.selectFirst("form#auth") == null) {
            findAuthLink(initial) ?: findAuthLink(Jsoup.parse(
                page(client, Request.Builder().url(forumHome).build()).text(),
                forumHome.toString(),
            ))
        } else null
        val html = formLink?.let { page(client, Request.Builder().url(it).build()) } ?: first
        val form = parseLoginForm(html.text(), html.url, html.charset) ?: throw AuthFailure(AuthProblem.Page)
        val picture = request(client, Request.Builder().url(form.image).header("Referer", html.url.toString()).build(), image = true)
        return LoginChallenge(form, picture.bytes, client, jar, html.url)
    }

    suspend fun signIn(challenge: LoginChallenge, login: String, password: String, digits: String, remember: Boolean): ForumAccount = lock.withLock {
        val form = challenge.form
        val body = form.body(login, password, digits, remember)
        val response = page(challenge.http, Request.Builder().url(form.post)
            .header("Origin", Site.HOME.trimEnd('/'))
            .header("Referer", challenge.page.toString())
            .post(body).build())
        if (challenge.cookies.memberId() == null) {
            val error = withContext(Dispatchers.Default) {
                Jsoup.parse(response.text()).selectFirst(".errorwrap, .error, .message.error, .error-message, h4:contains(Причина) + p")?.text().orEmpty()
            }
            val problem = if (error.contains("капч", ignoreCase = true) || error.contains("код с картин", ignoreCase = true)) {
                AuthProblem.Captcha
            } else AuthProblem.Denied
            throw AuthFailure(problem)
        }
        val identity = identity(challenge.http, challenge.cookies) ?: throw AuthFailure(AuthProblem.Denied)
        withContext(NonCancellable) {
            val persisted = remember && challenge.cookies.snapshot().isNotEmpty() && persist(identity, challenge.cookies)
            ForumAccount(identity.id, identity.name, challenge.http, challenge.cookies, persisted).also { current.value = it }
        }
    }

    private suspend fun persist(identity: ForumIdentity, cookies: ForumCookies): Boolean =
            withContext(Dispatchers.IO) {
                try {
                    store.save(SavedAccount(identity.id, identity.name, cookies.snapshot()))
                    true
                } catch (_: IOException) {
                    false
                } catch (_: GeneralSecurityException) {
                    false
                }
            }

    suspend fun signOut(): Boolean = lock.withLock {
        val active = current.value ?: return@withLock true
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                try {
                    store.clear()
                } catch (_: IOException) {
                    throw AuthFailure(AuthProblem.Storage)
                } catch (_: GeneralSecurityException) {
                    throw AuthFailure(AuthProblem.Storage)
                }
            }
            current.value = null
        }
        try {
            val identity = identity(active.http, active.cookies) ?: return@withLock true
            page(active.http, Request.Builder().url(identity.logout).build())
            active.cookies.memberId() == null
        } catch (_: AuthFailure) {
            false
        } finally {
            active.cookies.revoke()
        }
    }

    private fun client(jar: ForumCookies) = connection.newBuilder().cookieJar(jar)
        .followRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS).build()

    private suspend fun identity(http: OkHttpClient, cookies: ForumCookies): ForumIdentity? {
        val forum = page(http, Request.Builder().url(forumHome).build())
        return withContext(Dispatchers.Default) { parseIdentity(forum.text(), forum.url, cookies.memberId()) }
    }

    private suspend fun page(client: OkHttpClient, request: Request) = request(client, request)

    private suspend fun request(client: OkHttpClient, first: Request, image: Boolean = false): Payload = withContext(Dispatchers.IO) {
        var req = first
        repeat(4) {
            ensureActive()
            if (!Site.allowed(req.url)) throw AuthFailure(AuthProblem.Page)
            val call = client.newCall(req.newBuilder().header("User-Agent", SITE_USER_AGENT)
                .header("Accept", if (image) "image/*" else "text/html,application/xhtml+xml").build())
            val onCancel = launch(start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally { call.cancel() }
            }
            try {
                call.execute().use { response ->
                    if (response.header("cf-mitigated").equals("challenge", true)) {
                        throw AuthFailure(AuthProblem.Challenge, response.code)
                    }
                    if (response.code in listOf(301, 302, 303, 307, 308)) {
                        val next = response.header("Location")?.let(req.url::resolve)
                            ?: throw AuthFailure(AuthProblem.Page, response.code)
                        if (req.method != "GET" && response.code in listOf(307, 308)) throw AuthFailure(AuthProblem.Page, response.code)
                        req = Request.Builder().url(next).build()
                    } else {
                        val mime = response.body.contentType()
                        if (!response.isSuccessful) throw AuthFailure(
                            if (response.code == 403 || response.code == 401) AuthProblem.Denied else AuthProblem.Page,
                            response.code,
                        )
                        val max = if (image) 512L * 1024 else 4L * 1024 * 1024
                        if ((image && mime?.type != "image") || response.body.source().request(max + 1)) {
                            throw AuthFailure(if (image) AuthProblem.Captcha else AuthProblem.Page)
                        }
                        return@withContext Payload(req.url, response.body.bytes(), mime?.charset())
                    }
                }
            } catch (e: IOException) {
                ensureActive()
                if (e is AuthFailure) throw e
                val problem = when (e) {
                    is UnknownHostException -> AuthProblem.Dns
                    is SSLException -> AuthProblem.Tls
                    is SocketTimeoutException, is java.io.InterruptedIOException -> AuthProblem.Timeout
                    else -> AuthProblem.Connection
                }
                throw AuthFailure(problem)
            } finally {
                onCancel.cancel()
            }
        }
        throw AuthFailure(AuthProblem.Page)
    }
}

private class Payload(val url: HttpUrl, val bytes: ByteArray, val charset: Charset?) {
    fun text(): String {
        val prefix = bytes.take(4096).toByteArray().toString(Charsets.US_ASCII)
        return bytes.toString(charset ?: declaredCharset(prefix) ?: Charsets.UTF_8)
    }
}

private fun declaredCharset(html: String): Charset? {
    val match = Regex("""charset\s*=\s*["']?([a-zA-Z0-9_-]+)""", RegexOption.IGNORE_CASE).find(html) ?: return null
    return runCatching { Charset.forName(match.groupValues[1]) }.getOrNull()
}

internal fun parseLoginForm(html: String, page: HttpUrl, charset: Charset? = null): LoginForm? {
    val doc = Jsoup.parse(html, page.toString())
    val form = doc.selectFirst("form#auth[method=POST]:has(input[name=login]):has(input[name=password]):has(input[name=captcha])")
        ?: return null
    val post = page.resolve(form.attr("action"))?.takeIf {
        Site.allowed(it) && it.encodedPath == forumHome.encodedPath && it.queryParameter("act") == "auth" &&
            it.queryParameter("action") == null
    } ?: return null
    val image = form.selectFirst(".captcha img[src]")?.attr("src")?.let(page::resolve)?.takeIf(Site::allowed) ?: return null
    val hidden = form.select("input[type=hidden][name][value]").associate { it.attr("name") to it.attr("value") }
    if (listOf("captcha-time", "captcha-sig").any { hidden[it].isNullOrBlank() }) return null
    return LoginForm(
        post,
        image,
        hidden - setOf("return", "login", "password", "captcha", "remember", "nocaptcha"),
        charset ?: declaredCharset(html.take(4096)) ?: Charsets.UTF_8,
        form.selectFirst("input[type=checkbox][name=remember]")?.attr("value")?.ifBlank { "on" },
    )
}

internal fun findAuthLink(doc: Document): HttpUrl? {
    val base = doc.location().toHttpUrlOrNull() ?: return null
    return doc.select("a[href]").firstNotNullOfOrNull { link ->
        base.resolve(link.attr("href"))?.takeIf {
            Site.allowed(it) && it.encodedPath == forumHome.encodedPath && it.queryParameter("act") == "auth" &&
                it.queryParameter("action") == null && it.fragment == null && !it.queryParameter("k").isNullOrBlank()
        }
    }

}

internal fun parseIdentity(html: String, page: HttpUrl, member: String?): ForumIdentity? {
    if (member == null) return null
    val doc = Jsoup.parse(html, page.toString())
    val logout = doc.select("a[href]").firstNotNullOfOrNull { link ->
        page.resolve(link.attr("href"))?.takeIf { url ->
            Site.allowed(url) && url.encodedPath == forumHome.encodedPath &&
                (url.queryParameter("action") == "logout" ||
                    (url.queryParameter("act").equals("login", true) && url.queryParameter("CODE") == "03")) &&
                !url.queryParameter("k").isNullOrBlank()
        }
    } ?: return null
    val ownProfile = doc.select(".user_home a[href], #user-menu a[href], a[href*=showuser]").firstOrNull { link ->
        page.resolve(link.attr("href"))?.queryParameter("showuser") == member && link.text().isNotBlank()
    }
    return ForumIdentity(member, ownProfile?.text()?.takeIf { it.length <= 255 } ?: "ID $member", logout)
}

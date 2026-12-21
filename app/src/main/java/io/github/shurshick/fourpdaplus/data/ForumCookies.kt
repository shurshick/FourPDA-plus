package io.github.shurshick.fourpdaplus.data

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

internal val forumHome = (Site.HOME + "forum/index.php").toHttpUrl()
internal val forumLogin = forumHome.newBuilder().addQueryParameter("act", "auth").build()

internal class ForumCookies(initial: List<Cookie> = emptyList()) : CookieJar {
    private val cookies = initial.toMutableList()
    private var enabled = true

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (!enabled || !Site.allowed(url)) return
        for (cookie in cookies) {
            if (cookie.domain !in setOf("4pda.to", "www.4pda.to")) continue
            this.cookies.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
            if (cookie.expiresAt > System.currentTimeMillis()) this.cookies.add(cookie)
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!enabled || !Site.allowed(url)) return emptyList()
        cookies.removeAll { it.expiresAt <= System.currentTimeMillis() }
        return cookies.filter { it.matches(url) }.sortedByDescending { it.path.length }
    }

    @Synchronized
    fun snapshot(): List<Cookie> = cookies.filter { it.persistent && it.expiresAt > System.currentTimeMillis() }

    @Synchronized
    fun revoke() {
        enabled = false
        cookies.clear()
    }

    fun memberId(): String? = loadForRequest(forumHome).firstOrNull { it.name == "member_id" }
        ?.value?.takeIf { it.toLongOrNull()?.let { id -> id > 0 } == true }
}

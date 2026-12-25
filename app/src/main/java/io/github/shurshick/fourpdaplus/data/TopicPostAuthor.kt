package io.github.shurshick.fourpdaplus.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Element

private val avatarFolder = "https://s.4pda.to/forum/".toHttpUrl()
private val avatarSegment = Regex("""[\p{L}\p{N}_-][\p{L}\p{N}_. -]*""")
private val reputationNumber = Regex("""[+\-−]?\d+(?:[ \u00a0\u202f]\d{3})*""")

internal data class PostAuthor(val name: String, val member: String?)

internal fun Element.addPostAuthor(source: Element?, base: String): PostAuthor {
    val author = source?.selectFirst(".post_nick")
    val name = author?.postAuthorName().orEmpty()
    val member = author?.select("a[href]")?.firstNotNullOfOrNull { anchor ->
        val link = Site.link(base, anchor.attr("href")) ?: return@firstNotNullOfOrNull null
        if (Site.destination(link)?.kind == PageKind.Profile) link.queryParameter("showuser") else null
    }
    val details = Element("div").addClass("post-author-details")
    var reputation: String? = null
    if (member != null) {
        val profile = Site.profile(member).url
        val displayName = name.ifBlank { "Профиль" }
        val avatar = appendElement("a").addClass("post-avatar").attr("href", profile)
            .attr("aria-label", if (name.isBlank()) "Аватар автора" else "Аватар $name")
        val portrait = avatar.appendElement("span").addClass("post-portrait")
        if (name.isNotEmpty()) {
            val first = String(Character.toChars(name.codePointAt(0)))
            portrait.text(first.uppercase())
        }
        author.selectFirst("a[data-av]")?.attr("data-av")?.let(::topicAvatar)?.let {
            portrait.appendElement("img").attr("src", it).attr("alt", "").attr("loading", "lazy")
        }
        details.appendElement("a").attr("href", profile).text(displayName)
        reputation = source.select("a[href]").firstNotNullOfOrNull { anchor ->
            val link = Site.link(base, anchor.attr("href")) ?: return@firstNotNullOfOrNull null
            if (link.queryParameter("mid") == member && Site.destination(link)?.kind == PageKind.Reputation) {
                anchor.text().takeIf(reputationNumber::matches)
            } else null
        }
    } else if (name.isNotBlank()) {
        details.appendElement("b").text(name)
    }
    source?.selectFirst(".post_user_info > span")?.text()
        ?.takeIf { it.isNotBlank() && it.length <= 48 }?.let { rank ->
            details.appendElement("span").addClass("post-rank").text(rank)
        }
    val date = source?.selectFirst(".post_date")
    val number = date?.select("a")?.firstOrNull { it.text().matches(Regex("""#\d+""")) }?.text()
    val timestamp = date?.ownText()?.trim(' ', '|', '\u00a0').orEmpty().ifBlank {
        date?.clone()?.apply { select("a").remove() }?.text()?.trim(' ', '|', '\u00a0').orEmpty()
    }
    if (timestamp.isNotBlank() || number != null || reputation != null) {
        val byline = details.appendElement("div").addClass("post-byline")
        if (member != null && reputation != null) {
            byline.appendElement("a").addClass("post-reputation").attr("href", reputationPage(member).url)
                .attr("aria-label", "Реп. $reputation · История репутации · ${name.ifBlank { "Автор" }}")
                .text("Реп. $reputation")
        }
        if (timestamp.isNotBlank()) byline.appendElement("small").text(timestamp)
        number?.let { byline.appendElement("span").text(it) }
    }
    appendChild(details)
    return PostAuthor(name, member)
}

private fun topicAvatar(reference: String): String? {
    val parts = reference.trim().split('/')
    if (parts.size !in 1..2 || parts.any { !avatarSegment.matches(it) }) return null
    val folder = if (parts.size == 2 && !parts.first().all(Char::isDigit)) "style_avatars" else "uploads"
    return avatarFolder.newBuilder().addPathSegment(folder).apply {
        parts.forEach { addPathSegment(it) }
    }.build().toString()
}

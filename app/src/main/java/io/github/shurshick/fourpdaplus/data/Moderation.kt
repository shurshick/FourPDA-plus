package io.github.shurshick.fourpdaplus.data

import okhttp3.FormBody
import okhttp3.HttpUrl
import org.jsoup.Jsoup

internal data class ModeratedPost(val id: String, val author: String, val excerpt: String)

internal fun moderationUrl(topic: String, count: Int, rating: Int): HttpUrl {
    require(topic.toLongOrNull()?.let { it > 0 } == true && count in listOf(100, 500, 1000, 5000, 0) && rating in 0..4)
    return forumHome.newBuilder().addQueryParameter("act", "mmod").addQueryParameter("t", topic)
        .addQueryParameter("num", count.toString()).addQueryParameter("rating", rating.toString()).build()
}

internal fun HttpUrl.moderationFor(topic: String) = host == forumHome.host && isHttps && port == 443 &&
    encodedPath == forumHome.encodedPath && queryParameterValues("t") == listOf(topic) &&
    queryParameterValues("act") == listOf("mmod")

internal class ModerationForm(
    val topic: String, val source: HttpUrl, val action: HttpUrl,
    val posts: List<ModeratedPost>, val pages: List<Pair<String, HttpUrl>>,
    private val fields: List<Pair<String, String>>,
    val actions: Set<String>,
) {
    fun body(selected: Set<String>, moveTo: String?): FormBody {
        val command = if (moveTo == null) "del" else "mov"
        require(command in actions && selected.isNotEmpty() && posts.map { it.id }.toSet().containsAll(selected))
        require(moveTo == null || (moveTo.matches(Regex("[1-9][0-9]{0,17}")) && moveTo != topic))
        return FormBody.Builder().apply {
            fields.forEach { (key, value) -> add(key, value) }
            add("postsel2", selected.joinToString(","))
            add("postact", command)
            add("postarg", moveTo.orEmpty())
        }.build()
    }
}

internal fun parseModeration(topic: String, page: HtmlPage): ModerationForm? {
    val source = Site.link(page.url, page.url)?.takeIf { it.moderationFor(topic) } ?: return null
    val doc = Jsoup.parse(page.html, page.url)
    val form = doc.select("form[method=post]").singleOrNull { it.selectFirst("input[name^=postsel][type=checkbox]") != null }
        ?: return null
    val action = Site.link(page.url, form.attr("action").ifBlank { page.url })
        ?.takeIf { it.moderationFor(topic) } ?: return null
    val posts = form.select("input[type=checkbox]:not([disabled])").mapNotNull { box ->
        val id = box.attr("value")
        if (box.attr("name") != "postsel[]" || !id.matches(Regex("[1-9][0-9]{0,17}"))) return@mapNotNull null
        val row = box.closest("[id=anchor-p$id]") ?: return@mapNotNull null
        val author = row.selectFirst("a[href*=showuser]")?.text() ?: return@mapNotNull null
        ModeratedPost(id, author, row.text().removePrefix(author).trim().take(240))
    }.distinctBy { it.id }
    if (posts.isEmpty()) return null
    val fields = form.select("input[type=hidden][name]:not([disabled])").map {
        it.attr("name") to it.attr("value")
    }.filterNot { it.first in setOf("postsel2", "postact", "postarg", "postsel[]") }
    if (fields.any { (key, value) -> (key == "t" && value != topic) || (key == "act" && value != "mmod") }) return null
    val pages = doc.select("a[href]:not([id^=anchor-p] a)").mapNotNull { link ->
        val number = link.text().toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        val url = Site.link(page.url, link.attr("href"))?.takeIf { it.moderationFor(topic) } ?: return@mapNotNull null
        number.toString() to url
    }.distinctBy { it.second }
    val controls = form.select("input[name=postact],select[name=postact] option,button[name=postact]")
    val actions = controls.filterNot { it.hasAttr("disabled") || it.closest("select[disabled]") != null }
        .map { it.attr("value") }.intersect(setOf("mov", "del"))
    if (actions.isEmpty()) return null
    return ModerationForm(topic, source, action, posts, pages, fields, actions)
}

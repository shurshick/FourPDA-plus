package io.github.shurshick.fourpdaplus.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

internal val profileEditUrl = forumHome.newBuilder()
    .addQueryParameter("act", "UserCP").addQueryParameter("CODE", "01").build()

internal val profileLabels = mapOf(
    "rank-title" to "Статус", "signature" to "Подпись", "gender" to "Пол", "city" to "Город",
    "bdate" to "Дата рождения", "about" to "О себе", "contact-www" to "Сайт",
    "contact-icq" to "ICQ", "contact-tw" to "Twitter", "contact-xmpp" to "Jabber",
    "contact-tg" to "Telegram", "contact-vk" to "ВКонтакте", "contact-mail" to "Контактная почта",
    "contact-ms" to "Skype",
)

internal class ProfileForm(
    val action: HttpUrl,
    val values: Map<String, String>,
    val options: Map<String, String>,
    val limits: Map<String, Int>,
    val hidden: List<Pair<String, String>>,
)

internal fun parseProfileForm(doc: Document, owner: String): ProfileForm? {
    val form = doc.selectFirst("form[method=post]:has(input[name=action][value=save])") ?: return null
    val action = Site.link(doc.location(), form.attr("action"))?.takeIf {
        it.encodedPath == forumHome.encodedPath && it.queryParameterValues("showuser") == listOf(owner) &&
            it.queryParameterNames == setOf("showuser") && owner.toLongOrNull()?.let { id -> id > 0 } == true
    } ?: return null
    val fields = form.select("input[name], textarea[name], select[name]").filterNot {
        it.hasAttr("disabled") || it.attr("type") in listOf("submit", "button")
    }
    val hidden = fields.filter { it.attr("type") == "hidden" }.map { it.attr("name") to it.attr("value") }
    val options = form.select("select[name=gender] option[value]").associate { it.attr("value") to it.text() }
    val values = linkedMapOf<String, String>()
    val limits = mutableMapOf<String, Int>()
    for (field in fields) {
        if (field.attr("type") == "hidden") continue
        val name = field.attr("name")
        if (name !in profileLabels || name in values) return null
        values[name] = when (field.tagName()) {
            "select" -> (field.selectFirst("option[selected]") ?: field.selectFirst("option"))?.attr("value") ?: return null
            "textarea" -> field.wholeText()
            else -> field.attr("value")
        }
        field.attr("maxlength").toIntOrNull()?.takeIf { it > 0 }?.let { limits[name] = it }
    }
    if (values.isEmpty() || "action" to "save" !in hidden) return null
    return ProfileForm(action, values, options, limits, hidden)
}

internal fun articleNumber(url: String): String? = Site.link(url, url)?.takeIf {
    Site.destination(it)?.kind == PageKind.Article
}?.pathSegments?.getOrNull(3)

internal fun Document.commentForm(article: String): Element? {
    val form = selectFirst("form#commentform[method=post]") ?: return null
    val action = Site.link(location(), form.attr("action")) ?: return null
    val field = form.selectFirst("textarea[name=comment]") ?: return null
    if (field.hasAttr("disabled") && !form.text().contains("дождитесь загрузки скриптов", true)) return null
    return form.takeIf {
        action.encodedPath == "/wp-comments-post.php" && action.query == null &&
            it.selectFirst("[name=comment_post_ID]")?.attr("value") == article &&
            it.selectFirst("[name=submit]:not([disabled])") != null && it.selectFirst("[name*=captcha]") == null
    }
}

internal data class NewsRating(val vote: Int, val count: Int, val allowed: Boolean)

internal fun Document.newsRatings(article: String): Map<String, NewsRating> {
    val start = "ModKarma({\"$article\":{"
    val script = select("script").firstOrNull { start in it.data() }?.data() ?: return emptyMap()
    val data = script.substringAfter(start).substringBefore('}')
    val level = Regex("""\},\s*(-?\d+)\)""").find(script.substringAfter(start))?.groupValues?.get(1)?.toIntOrNull()
        ?: return emptyMap()
    return Regex(""""(\d+)":\[\s*(-?\d+),\s*-?\d+,\s*(\d+),\s*(\d+)""").findAll(data).associate { m ->
        val (id, vote, locked, count) = m.destructured
        id to NewsRating(vote.toIntOrNull() ?: -1, count.toIntOrNull() ?: 0,
            level > -10 && vote == "0" && (level > 10 || locked == "0"))
    }
}

internal class Community(private val http: SiteHttp, private val owner: String, private val active: () -> Boolean) {
    private suspend fun read(url: HttpUrl): Document? {
        if (!active()) return null
        val page = (http.get(url.toString()) as? FetchResult.Ok)?.page ?: return null
        if (!active()) return null
        return withContext(Dispatchers.Default) { Jsoup.parse(page.html, page.url) }
    }

    suspend fun profile(): ProfileForm? = withContext(Dispatchers.Default) {
        read(profileEditUrl)?.let { parseProfileForm(it, owner) }
    }

    suspend fun saveProfile(original: ProfileForm, values: Map<String, String>): Boolean {
        if (original.values.keys != values.keys || values == original.values ||
            values.any { (name, value) -> value.length > (original.limits[name] ?: Int.MAX_VALUE) ||
                name == "gender" && value !in original.options }) return false
        val latest = profile() ?: return false
        if (latest.values != original.values || latest.action != original.action || !active()) return false
        val fields = latest.hidden + values.toList()
        if (!http.sendChange(latest.action, profileEditUrl, encodePostFields(fields))) return false
        return profile()?.values == values
    }

    suspend fun like(source: HttpUrl, id: String): Boolean {
        val article = articleNumber(source.toString()) ?: return false
        val doc = read(source) ?: return false
        if (doc.newsRatings(article)[id]?.allowed != true || !active()) return false
        val url = forumHome.newBuilder().encodedPath("/pages/karma")
            .addQueryParameter("p", article).addQueryParameter("c", id).addQueryParameter("v", "1").build()
        if (!http.sendChange(url, source)) return false
        return read(source)?.newsRatings(article)?.get(id)?.vote == 1
    }

    suspend fun comment(source: HttpUrl, parent: String, text: String): Boolean {
        val article = articleNumber(source.toString()) ?: return false
        if (text.isBlank() || !parent.matches(Regex("0|[1-9][0-9]{0,17}"))) return false
        val doc = read(source) ?: return false
        val form = doc.commentForm(article) ?: return false
        if (form.selectFirst("textarea[name=comment]")?.attr("maxlength")?.toIntOrNull()?.let { text.length > it } == true)
            return false
        if (parent != "0" && doc.selectFirst("#comment-$parent [data-comment=$parent][data-callfn=commentform_move]") == null) return false
        val before = doc.select(".comment-list div[id^=comment-]").eachAttr("id").toSet()
        val target = Site.link(doc.location(), form.attr("action")) ?: return false
        val body = FormBody.Builder(Charsets.UTF_8).add("comment_post_ID", article).add("comment_ID", "0")
            .add("comment_reply_ID", parent).add("comment_reply_dp", if (parent == "0") "0" else "1")
            .add("comment", text.trim()).add("submit", form.selectFirst("[name=submit]")!!.text().ifBlank { "Комментировать" }).build()
        if (!active() || !http.sendChange(target, source, body)) return false
        val after = read(source) ?: return false
        val normalized = text.trim().replace(Regex("""\s+"""), " ")
        return after.select(".comment-list li > div[id^=comment-]").any { row ->
            val link = row.selectFirst(".comment-avatar[href]")?.absUrl("href")
            row.id() !in before && link != null && Site.link(after.location(), link)?.queryParameter("showuser") == owner &&
                row.selectFirst(".content")?.text() == normalized
        }
    }
}

// Never save authenticated page chrome, comment forms or votes in the shared public cache.
internal fun Page.Reader.offlineArticle(): String {
    val article = Element("article")
    article.appendElement("h1").text(title)
    article.append(html)
    article.select("#comments, .news-actions, form, script").remove()
    return article.outerHtml()
}

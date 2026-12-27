package io.github.shurshick.fourpdaplus.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

data class ReputationAction(val post: String, val member: String, val increase: Boolean) {
    val url get() = forumHome.newBuilder().addQueryParameter("act", "rep")
        .addQueryParameter("view", if (increase) "win_add" else "win_minus")
        .addQueryParameter("mid", member).addQueryParameter("p", post).build().toString()
}

internal fun reputationActions(header: Element, base: String, viewer: String?, post: String, member: String): List<ReputationAction> {
    if (viewer == null || viewer == member) return emptyList()
    return header.select("a[href*=win_]").mapNotNull { anchor ->
        val url = Site.link(base, anchor.attr("href")) ?: return@mapNotNull null
        if (url.encodedPath != forumHome.encodedPath || url.queryParameter("act") != "rep" ||
            url.queryParameter("mid") != member || url.queryParameter("p") != post) return@mapNotNull null
        when (url.queryParameter("view")) {
            "win_add" -> ReputationAction(post, member, true)
            "win_minus" -> ReputationAction(post, member, false)
            else -> null
        }
    }.distinct()
}

internal class ReputationForm(val action: ReputationAction, private val fields: Map<String, String>, val maxLength: Int) {
    fun body(reason: String): FormBody {
        require(reason.isNotBlank() && reason.length <= maxLength)
        val encoding = charset("windows-1251")
        require(encoding.newEncoder().canEncode(reason))
        return FormBody.Builder(encoding).apply {
            fields.forEach { (name, value) -> add(name, value) }
            add("message", reason.trim())
        }.build()
    }
}

internal fun reputationForm(action: ReputationAction, source: HtmlPage): ReputationForm? {
    val form = Jsoup.parse(source.html, source.url).selectFirst("form:has([name=message])") ?: return null
    if (!form.attr("method").equals("post", true)) return null
    val target = Site.link(source.url, form.attr("action").ifEmpty { source.url }) ?: return null
    if (target.encodedPath != forumHome.encodedPath) return null
    val fields = form.select("input[type=hidden][name]").associate { it.attr("name") to it.attr("value") }
    if (fields["act"] != "rep" || fields["p"] != action.post || fields["mid"] != action.member) return null
    if (if (action.increase) fields["type"] !in setOf("add", "plus") else fields["type"] != "minus") return null
    val limit = form.selectFirst("[name=message]")?.attr("maxlength")?.toIntOrNull()?.takeIf { it > 0 } ?: 1000
    return ReputationForm(action, fields, limit)
}

internal suspend fun SiteHttp.loadReputationForm(action: ReputationAction): ReputationForm? {
    val result = get(action.url) as? FetchResult.Ok ?: return null
    return withContext(Dispatchers.Default) { reputationForm(action, result.page) }
}

internal fun reputationFeedback(html: String): String {
    val doc = Jsoup.parse(html)
    val error = doc.selectFirst(".errorwrap, .msgbox.error, .form-error")?.text()
        ?: if (doc.title().contains("Ошибка", true)) doc.selectFirst(".content")?.text() else null
    if (!error.isNullOrBlank()) return error.take(350)
    if (doc.selectFirst("form#auth") != null) return "Войдите в 4PDA повторно"
    return if (Regex("репутация.{0,50}(изменена|повышена|понижена)", RegexOption.IGNORE_CASE).containsMatchIn(doc.text()))
        "Репутация изменена" else "Ответ не подтверждён. Проверьте историю репутации перед повтором."
}

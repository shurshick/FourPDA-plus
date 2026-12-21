package io.github.shurshick.fourpdaplus.data

import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import org.jsoup.Jsoup

internal data class SearchQuery(
    val text: String,
    val author: String,
    val forum: String?,
    val topic: String?,
    val subforums: Boolean,
    val source: String,
    val sort: String,
    val posts: Boolean,
) {
    fun url(): HttpUrl = forumHome.newBuilder()
        .addQueryParameter("act", "search")
        .addEncodedQueryParameter("query", URLEncoder.encode(text.trim(), "windows-1251"))
        .addEncodedQueryParameter("username", URLEncoder.encode(author.trim(), "windows-1251"))
        .apply {
            forum?.let { addQueryParameter("forums[]", it) }
            topic?.let { addQueryParameter("topics[]", it) }
        }
        .addQueryParameter("subforums", if (subforums) "1" else "0")
        .addQueryParameter("source", source)
        .addQueryParameter("sort", sort)
        .addQueryParameter("result", if (posts) "posts" else "topics")
        .addQueryParameter("noform", "1")
        .build()
}

internal data class SearchResults(val entries: List<Entry>, val next: HttpUrl?)

internal suspend fun searchForum(http: SiteHttp, url: HttpUrl): SearchResults {
    return when (val result = http.get(url.toString())) {
        is FetchResult.Failed -> throw FavoritesFailure(result.failure)
        is FetchResult.Ok -> withContext(Dispatchers.Default) {
            parseSearch(result.page) ?: throw FavoritesFailure(
                LoadFailure(FailureReason.Unexpected, result.page.millis, 200),
            )
        }
    }
}

internal fun parseSearch(page: HtmlPage): SearchResults? {
    val current = Site.link(page.url, page.url) ?: return null
    if (!current.queryParameter("act").equals("search", true)) return null
    val doc = Jsoup.parse(page.html, page.url)
    if (doc.selectFirst("form#auth") != null) return null
    val posts = doc.select(".cat_name:has(a[href*=showtopic]), .topic_title_post:has(a[href*=showtopic])").mapNotNull { row ->
        val anchors = row.select("a[href*=showtopic]")
        val title = anchors.firstOrNull()?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val bodyRow = row.parents().firstOrNull { parent ->
            parent.select(".post_body").size == 1 && parent.select(".cat_name, .topic_title_post").size == 1
        }
        val post = bodyRow?.selectFirst(".post_date a[href*=p=], a[href*=view=findpost]")?.absUrl("href")
        val link = Site.link(page.url, post ?: anchors.firstOrNull()?.attr("href").orEmpty())?.let(Site::destination) ?: return@mapNotNull null
        Entry(link, title, bodyRow?.selectFirst(".post_body")?.text().orEmpty().take(600),
            bodyRow?.selectFirst(".post_date")?.text().orEmpty())
    }
    val topics = doc.select("table:has(th:contains(Название темы)) tr:has(td), .topic_title:has(a[href*=showtopic])")
        .mapNotNull { row ->
            val anchor = row.selectFirst("a[id^=tid-link][href], a[href*=showtopic]:not([href*=view=])") ?: return@mapNotNull null
            val title = anchor.text().takeIf(String::isNotBlank) ?: return@mapNotNull null
            val key = Site.link(page.url, anchor.attr("href"))?.let(Site::destination) ?: return@mapNotNull null
            Entry(key, title, row.selectFirst(".desc, .topic_desc")?.text().orEmpty(),
                unread = row.selectFirst("a[href*=view=getnewpost]") != null)
        }
    val entries = (if (posts.isEmpty()) topics else posts).distinctBy { it.key }
    if (entries.isEmpty() && !Regex("""ничего не найдено|не удалось найти|поиск не дал|нет результатов|не найдено ни одн""")
            .containsMatchIn(doc.text().lowercase())) return null
    val offset = current.queryParameter("st")?.toIntOrNull() ?: 0
    val next = doc.select(".pagination a[href], .pagelink a[href], .pagelinklast a[href]")
        .mapNotNull { Site.link(page.url, it.attr("href")) }
        .filter { it.queryParameter("act").equals("search", true) }
        .filter { (it.queryParameter("st")?.toIntOrNull() ?: 0) > offset }
        .minByOrNull { it.queryParameter("st")?.toIntOrNull() ?: 0 }
    return SearchResults(entries, next)
}

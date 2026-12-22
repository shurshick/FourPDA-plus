package io.github.shurshick.fourpdaplus.data

import okhttp3.HttpUrl
import org.jsoup.nodes.Document

data class ForumPager(
    val page: Int,
    val count: Int?,
    val previous: PageKey?,
    val next: PageKey?,
    val first: PageKey,
    val last: PageKey?,
    val step: Int?,
) {
    fun key(number: Int): PageKey? {
        if (number < 1 || (count != null && number > count)) return null
        if (number == 1) return first
        val offset = (number - 1L) * (step ?: return null)
        if (offset > Int.MAX_VALUE) return null
        val base = Site.link(first.url, first.url) ?: return null
        return PageKey(first.kind, base.newBuilder().setQueryParameter("st", offset.toString()).build().toString())
    }
}

internal fun forumPager(doc: Document, kind: PageKind, matches: ((HttpUrl) -> Boolean)? = null): ForumPager? {
    val current = Site.link(doc.location(), doc.location()) ?: return null
    val field = if (kind == PageKind.Topic) "showtopic" else "showforum"
    val id = current.queryParameter(field)
    val sameList = matches ?: if (id == null) return null else { link: HttpUrl -> link.queryParameter(field) == id }
    val offset = current.postOffset()
    val page = doc.selectFirst(".pagination .pagecurrent")?.text()?.toIntOrNull() ?: if (offset == 0) 1 else return null
    val links = doc.select(".pagination a[href]").mapNotNull { anchor ->
        val link = Site.link(doc.location(), anchor.attr("href")) ?: return@mapNotNull null
        if (!sameList(link)) return@mapNotNull null
        anchor to link
    }
    if (links.isEmpty()) return null
    val step = links.firstNotNullOfOrNull { (anchor, url) ->
        val target = anchor.text().toIntOrNull()?.takeIf { it != page } ?: return@firstNotNullOfOrNull null
        val delta = url.postOffset() - offset
        (delta / (target - page)).takeIf { it > 0 && delta % (target - page) == 0 }
    }
    val count = doc.select(".pagination").firstNotNullOfOrNull {
        Regex("""(\d+)\s*страниц""", RegexOption.IGNORE_CASE).find(it.text())?.groupValues?.get(1)?.toIntOrNull()
    }
    val firstUrl = current.newBuilder().removeAllQueryParameters("st").fragment(null)
    if (kind == PageKind.Topic) firstUrl.removeAllQueryParameters("view").removeAllQueryParameters("p")
    val first = PageKey(kind, firstUrl.build().toString())

    val previous = links.map { it.second }.filter { it.postOffset() < offset }.maxByOrNull(HttpUrl::postOffset)
    val next = links.map { it.second }.filter { it.postOffset() > offset }.minByOrNull(HttpUrl::postOffset)
    val last = links.firstOrNull { (anchor, _) -> anchor.text() == "»" || anchor.parent()?.hasClass("pagelinklast") == true }?.second
    val pager = ForumPager(page, count, previous?.pageKey(kind), next?.pageKey(kind), first, last?.pageKey(kind), step)
    return if (pager.last == null && count != null) pager.copy(last = pager.key(count)) else pager
}

internal const val POST_MENU_PARAMETER = "fp_post"
internal const val POST_QUOTE_PARAMETER = "fp_quote"

internal fun postTarget(url: String): String? = Site.link(url, url)?.let { link ->
    link.fragment?.removePrefix("entry")?.takeIf { it.matches(Regex("""\d{1,15}""")) }
        ?: link.queryParameter("p")?.takeIf { it.matches(Regex("""\d{1,15}""")) }
}

private fun HttpUrl.postOffset() = queryParameter("st")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
private fun HttpUrl.pageKey(kind: PageKind) = when (kind) {
    PageKind.Mentions, PageKind.Reputation -> Site.destination(this)?.takeIf { it.kind == kind }
    else -> PageKey(kind, toString())
}

package io.github.shurshick.fourpdaplus.data

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.safety.Safelist

data class Entry(
    val key: PageKey,
    val title: String,
    val summary: String = "",
    val metadata: String = "",
    val category: String = "",
    val image: String? = null,
    val unread: Boolean = false,
)

sealed interface Page {
    data class Listing(val title: String, val entries: List<Entry>, val next: PageKey?) : Page
    data class Reader(
        val title: String,
        val html: String,
        val previous: PageKey? = null,
        val next: PageKey? = null,
        val pageNumber: String? = null,
    ) : Page
}

internal fun interface PageParser {
    fun parse(key: PageKey, page: HtmlPage): Page?
}

internal class FourPdaParser : PageParser {
    override fun parse(key: PageKey, page: HtmlPage): Page? {
        val doc = Jsoup.parse(page.html, page.url)
        return when (key.kind) {
            PageKind.Feed -> feed(doc)
            PageKind.Article -> article(doc)
            PageKind.Forum -> topics(doc)
            PageKind.Topic -> topic(doc)
        }
    }

    private fun feed(doc: Document): Page.Listing? {
        val entries = doc.select("article.post").mapNotNull { item ->
            val link = (item.selectFirst("h2 a[href], h3 a[href], a[itemprop=headline][href]") ?: item.selectFirst("a[title][href]")) ?: return@mapNotNull null
            val key = Site.link(doc.location(), link.attr("href"))
                ?.let(Site::destination)?.takeIf { it.kind == PageKind.Article } ?: return@mapNotNull null
            val title = link.attr("title").trim().ifBlank { link.text() }
            if (title.isBlank() || item.selectFirst("meta[itemprop=datePublished], .v-count") == null) return@mapNotNull null
            Entry(
                key,
                title,
                item.selectFirst("[itemprop=description]")?.text().orEmpty(),
                item.selectFirst("meta[itemprop=datePublished]")?.attr("content")?.take(10).orEmpty(),
                item.selectFirst("a.label")?.text().orEmpty(),
                item.selectFirst("img[itemprop=image][src]")?.absUrl("src")?.takeIf { it.startsWith("https://") },
            )
        }.distinctBy { it.key }
        if (entries.isEmpty()) return null
        val page = Site.link(doc.location(), doc.location()) ?: return null
        val index = Regex("""/page/(\d+)/?$""").find(page.encodedPath)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val next = doc.select("a[rel=next], .page-nav a").mapNotNull { anchor ->
            Site.link(doc.location(), anchor.attr("href"))
        }.firstOrNull { it.encodedPath.endsWith("/page/"+(index+1)+"/") || it.encodedPath.endsWith("/page/"+(index+1)) }
        return Page.Listing("Новости", entries, next?.let { PageKey(PageKind.Feed, it.toString()) })
    }

    private fun article(doc: Document): Page.Reader? {
        val container = doc.selectFirst("div.article:has(.article-header), article:has(h1)") ?: return null
        val title = container.selectFirst("h1")?.text()?.takeIf { it.isNotBlank() } ?: return null
        val body = container.clone()
        body.select("h1, form, button, iframe").remove()
        val comments = doc.selectFirst(".comment-box .comment-list")
        if (comments != null && body.selectFirst(".comment-list") == null) {
            body.appendElement("h2").text("Комментарии")
            body.appendChild(comments.clone())
        }
        return Page.Reader(title, clean(body.html(), doc.location()))
    }

    private fun topics(doc: Document): Page.Listing? {
        val entries = doc.select(".topic_title:has(a[href*=showtopic]), tr:has(a[href*=showtopic])").mapNotNull { row ->
            val anchor = row.selectFirst("a[id^=tid-link][href], a[href*=showtopic]:not([href*=view=])")
                ?: return@mapNotNull null
            val card = if (row.hasClass("topic_title")) row.parent() ?: row else row
            val link = Site.link(doc.location(), anchor.attr("href")) ?: return@mapNotNull null
            val key = Site.destination(link) ?: return@mapNotNull null
            val title = anchor.text().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Entry(
                key,
                title,
                card.selectFirst("span[id^=tid-desc], .topic_desc")?.text().orEmpty(),
                card.selectFirst(".lastaction")?.text().orEmpty(),
                unread = card.selectFirst("a[href*=view=getnewpost]") != null,
            )
        }.distinctBy { it.key }
        if (entries.isEmpty()) return null
        return Page.Listing(doc.title().removeSuffix(" - 4PDA").trim(), entries, neighbor(doc, PageKind.Forum, true))
    }

    private fun topic(doc: Document): Page.Reader? {
        val title = doc.title().removeSuffix(" - 4PDA").trim().ifBlank {
            doc.selectFirst(".topic_title_post, .maintitle")?.text().orEmpty()
        }.takeIf { it.isNotBlank() } ?: return null
        val posts = doc.select(".post_body")
        if (posts.isEmpty()) return null
        val body = Element("div")
        for (post in posts) {
            val section = body.appendElement("section")
            val row = post.closest("table")
            row?.selectFirst("a[href*=showuser]")?.let { section.appendElement("header").appendChild(it.clone()) }
            section.appendChild(post.clone())
        }
        return Page.Reader(
            title,
            clean(body.html(), doc.location()),
            neighbor(doc, PageKind.Topic, false),
            neighbor(doc, PageKind.Topic, true),
            doc.selectFirst(".pagination .pagecurrent")?.text(),
        )
    }

    private fun neighbor(doc: Document, kind: PageKind, next: Boolean): PageKey? {
        val current = Site.link(doc.location(), doc.location()) ?: return null
        val offset = current.queryParameter("st")?.toIntOrNull() ?: 0
        val parameter = if (kind == PageKind.Topic) "showtopic" else "showforum"
        return doc.select(".pagination a[href]").mapNotNull { Site.link(doc.location(), it.attr("href")) }
            .filter { it.queryParameter(parameter) == current.queryParameter(parameter) }
            .map { it to (it.queryParameter("st")?.toIntOrNull() ?: 0) }
            .filter { if (next) it.second > offset else it.second < offset }
            .minByOrNull { kotlin.math.abs(it.second.toLong() - offset) }
            ?.first?.let { PageKey(kind, it.toString()) }
    }

    private fun clean(html: String, base: String): String = Jsoup.clean(
        html,
        base,
        Safelist.relaxed()
            .addTags("section", "header", "details", "summary", "s")
            .removeProtocols("img", "src", "http")
            .addEnforcedAttribute("a", "rel", "noreferrer"),
    )
}

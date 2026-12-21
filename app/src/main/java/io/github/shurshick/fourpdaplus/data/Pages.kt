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
    val firstUnread: PageKey? = null,
    val lastPost: PageKey? = null,
    val unreadCount: Int = 0,
)

sealed interface Page {
    data class Listing(
        val title: String,
        val entries: List<Entry>,
        val next: PageKey?,
        val pager: ForumPager? = null,
        val emptyMessage: String? = null,
        val qmsRecipient: String? = null,
    ) : Page

    data class Profile(val value: ForumProfile) : Page

    data class QmsChat(val reader: Reader, val messages: List<QmsMessage>, val canReply: Boolean) : Page

    data class Reputation(
        val title: String,
        val items: List<ReputationEvent>,
        val pager: ForumPager?,
    ) : Page
    data class Reader(
        val title: String,
        val html: String,
        val previous: PageKey? = null,
        val next: PageKey? = null,
        val pageNumber: String? = null,
        val pager: ForumPager? = null,
        val target: String? = null,
        val forum: PageKey? = null,
        val pageFiles: List<String> = emptyList(),
        val readers: List<Entry> = emptyList(),
        val editablePosts: Set<String> = emptySet(),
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
            PageKind.Topic -> topic(doc, key)
            PageKind.Profile -> parseProfile(doc)
            PageKind.Rules -> rules(doc)
            PageKind.Writers -> writers(doc)
            PageKind.Mentions -> parseMentions(doc)
            PageKind.Leaders -> parseLeaders(doc)
            PageKind.Reputation -> parseReputation(doc)
            PageKind.Qms -> parseQms(doc)
            PageKind.Favorites, PageKind.Attachment -> null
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
            val topicId = topicId(key.url)
            fun jump(view: String): PageKey? = card.select("a[href]").firstNotNullOfOrNull { anchor ->
                val url = Site.link(doc.location(), anchor.attr("href")) ?: return@firstNotNullOfOrNull null
                if (url.queryParameter("showtopic") == topicId && url.queryParameter("view") == view) Site.destination(url) else null
            }
            val unread = jump("getnewpost")
            Entry(
                key,
                title,
                card.selectFirst("span[id^=tid-desc], .topic_desc")?.text().orEmpty(),
                card.selectFirst(".lastaction")?.text().orEmpty(),
                unread = unread != null,
                firstUnread = unread,
                lastPost = jump("getlastpost"),
            )
        }.distinctBy { it.key }
        if (entries.isEmpty()) return null
        val pager = forumPager(doc, PageKind.Forum)
        return Page.Listing(doc.title().removeSuffix(" - 4PDA").trim(), entries, pager?.next ?: neighbor(doc, PageKind.Forum, true), pager)
    }

    private fun topic(doc: Document, key: PageKey): Page.Reader? {
        val title = doc.title().removeSuffix(" - 4PDA").trim().ifBlank {
            doc.selectFirst(".topic_title_post, .maintitle")?.text().orEmpty()
        }.takeIf { it.isNotBlank() } ?: return null
        val posts = doc.select(".post_body")
        if (posts.isEmpty()) return null
        val body = Element("div")
        val editablePosts = mutableSetOf<String>()
        val topicUrl = forumHome.newBuilder().addQueryParameter("showtopic", topicId(key.url))
        for (post in posts) {
            val section = body.appendElement("section")
            val id = post.id().removePrefix("post-main-").takeIf { it.matches(Regex("""\d{1,15}""")) }
            if (id != null) section.attr("id", "entry$id")
            val row = post.parents().firstOrNull { it.selectFirst(".post_nick, .post_date") != null }
            val header = section.appendElement("header").addClass("post-header")
            val metadata = header.appendElement("div").addClass("post-meta")
            val author = row?.selectFirst(".post_nick")
            val profile = author?.selectFirst("a[href*=showuser]")
            val name = author?.select(".dropdown > a, a[data-av]")?.firstNotNullOfOrNull { anchor ->
                anchor.ownText().takeIf(String::isNotBlank)
            } ?: profile?.ownText()?.takeIf { it.isNotBlank() && it != "Профиль" } ?: author?.ownText().orEmpty()
            if (profile != null) metadata.appendElement("a").attr("href", profile.attr("href"))
                .text(name.ifBlank { "Профиль" })
            else if (name.isNotBlank()) metadata.appendElement("b").text(name)
            row?.selectFirst(".post_date")?.text()?.takeIf(String::isNotBlank)?.let { date ->
                metadata.appendElement("small").text(date)
            }
            val message = post.clone()
            message.select("[id]").removeAttr("id")
            for (spoiler in message.select(".post-block.spoil:has(> .block-body)")) {
                val details = Element("details")
                details.appendElement("summary").text(spoiler.children().firstOrNull { it.hasClass("block-title") }?.text().orEmpty().ifBlank { "Спойлер" })
                spoiler.children().firstOrNull { it.hasClass("block-body") }?.childNodesCopy()?.forEach(details::appendChild)
                spoiler.replaceWith(details)
            }
            for (quote in message.select(".post-block.quote:has(> .block-body)")) {
                quote.tagName("blockquote")
            }
            if (id != null) {
                header.appendElement("a").addClass("post-menu").attr("aria-label", "Действия с сообщением")
                    .attr("href", topicUrl.setQueryParameter(POST_MENU_PARAMETER, id).build().toString()).text("⋮")
                if (row?.select("a[href]")?.any { link ->
                    validPostLink(doc.location(), link.attr("href"))?.let {
                        it.queryParameter("p") == id &&
                            (it.queryParameter("do") == "edit_post" || it.queryParameter("CODE") == "08")
                    } == true
                } == true) editablePosts.add(id)
            }
            message.select("[class]").removeAttr("class")
            section.appendChild(message.addClass("post-text"))
        }
        val pager = forumPager(doc, PageKind.Topic)
        val forum = doc.select("#navstrip a[href], .ipb-nav a[href], .breadcrumbs a[href]").mapNotNull {
            Site.link(doc.location(), it.attr("href"))?.let(Site::destination)?.takeIf { link -> link.kind == PageKind.Forum }
        }.lastOrNull()
        val files = posts.select("a[href]").mapNotNull { anchor ->
            attachmentLink(doc.location(), anchor.attr("href"), anchor.text())?.url?.toString()
        }.distinct()
        return Page.Reader(
            title,
            clean(body.html(), doc.location()),
            pager?.previous ?: neighbor(doc, PageKind.Topic, false),
            pager?.next ?: neighbor(doc, PageKind.Topic, true),
            doc.selectFirst(".pagination .pagecurrent")?.text(),
            pager,
            postTarget(doc.location()) ?: postTarget(key.url),
            forum,
            files,
            doc.select("a[title$=читает][href]").mapNotNull { reader ->
                val profile = Site.link(doc.location(), reader.attr("href"))?.let(Site::destination)
                    ?.takeIf { it.kind == PageKind.Profile } ?: return@mapNotNull null
                Entry(profile, reader.text())
            }.distinctBy(Entry::key),
            editablePosts = editablePosts,
        )
    }

    private fun rules(doc: Document): Page.Reader? {
        val content = doc.selectFirst(".tablepad, .postcolor") ?: return null
        val title = doc.selectFirst(".maintitle")?.text().orEmpty().ifBlank { "Правила форума" }
        return Page.Reader(title, clean(content.html(), doc.location()))
    }

    private fun writers(doc: Document): Page.Listing? {
        val rows = doc.select(".post_header:has(a[href*=showuser])").mapNotNull { row ->
            val link = row.selectFirst("a[href*=showuser]") ?: return@mapNotNull null
            val profile = Site.link(doc.location(), link.attr("href"))?.let(Site::destination) ?: return@mapNotNull null
            val count = row.select("a").getOrNull(1)?.text()?.toIntOrNull() ?: row.ownText().toIntOrNull()
            Entry(profile, link.text(), count?.let { "Сообщений: $it" }.orEmpty())
        }.distinctBy(Entry::key)
        return if (rows.isEmpty()) null else Page.Listing("Авторы сообщений", rows, null)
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
            .addTags("section", "header", "footer", "details", "summary", "s")
            .addAttributes("section", "id")
            .addAttributes("header", "class")
            .addAttributes("div", "class")
            .addAttributes("a", "class", "aria-label")
            .removeProtocols("img", "src", "http")
            .addEnforcedAttribute("a", "rel", "noreferrer"),
    )
}

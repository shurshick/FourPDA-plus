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

internal fun Entry.matchesFilter(query: String): Boolean {
    val term = query.trim()
    return term.isEmpty() || title.contains(term, ignoreCase = true) ||
        summary.contains(term, ignoreCase = true) || category.contains(term, ignoreCase = true)
}

internal fun newsSearch(query: String): PageKey {
    val text = query.trim()
    require(text.isNotEmpty())
    val encoding = if (charset("windows-1251").newEncoder().canEncode(text)) "windows-1251" else "UTF-8"
    return PageKey(PageKind.Feed, Site.HOME + "news/?s=" + java.net.URLEncoder.encode(text, encoding))
}

internal fun PageKey.newsQuery(): String? {
    if (kind != PageKind.Feed) return null
    val link = Site.link(url, url) ?: return null
    if (link.encodedPath !in setOf("/", "/news/") || link.queryParameterNames != setOf("s")) return null
    val text = link.queryParameter("s") ?: return null
    if ('\uFFFD' !in text) return text.trim().takeIf { it.isNotEmpty() }
    val encoded = link.encodedQuery ?: return null
    return runCatching {
        java.net.URLDecoder.decode(encoded.substringAfter('='), "windows-1251").trim()
    }.getOrNull()?.takeIf { it.isNotEmpty() }
}

sealed interface Page {
    data class Listing(
        val title: String,
        val entries: List<Entry>,
        val next: PageKey?,
        val pager: ForumPager? = null,
        val emptyMessage: String? = null,
        val qmsRecipient: String? = null,
        val removableThreads: Set<String> = emptySet(),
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
        val signaturePosts: Set<String> = emptySet(),
        val comments: Int = 0,
        val canComment: Boolean = false,
        val articleLikes: Int? = null,
        val canLike: Boolean = false,
        val replies: Map<String, String> = emptyMap(),
        val likeTargets: Set<String> = emptySet(),
        val authors: Map<String, String> = emptyMap(),
        val votable: Set<String> = emptySet(),
        val reputationActions: List<ReputationAction> = emptyList(),
    ) : Page
}

internal fun interface PageParser {
    fun parse(key: PageKey, page: HtmlPage): Page?
}

private val postFontSize = Regex("""(?:^|;)\s*font-size\s*:\s*(\d{1,2}(?:\.\d+)?)\s*(pt|px)\s*(?=;|$)""", RegexOption.IGNORE_CASE)

internal class FourPdaParser(private val viewer: String? = null) : PageParser {
    override fun parse(key: PageKey, page: HtmlPage): Page? {
        val doc = Jsoup.parse(page.html, page.url)
        return when (key.kind) {
            PageKind.Devices -> deviceList(doc)
            PageKind.Device -> deviceCard(doc)
            PageKind.Feed -> if (Site.link(key.url, key.url)?.queryParameter("s") != null &&
                Site.link(doc.location(), doc.location())?.queryParameter("s") == null) null else feed(doc)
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
        val page = Site.link(doc.location(), doc.location()) ?: return null
        val search = page.encodedQuery?.split('&')?.firstOrNull { it.startsWith("s=") }
        val searchList = if (search != null) doc.selectFirst("ul.search-list") else null
        val entries = if (searchList != null) searchList.children().mapNotNull { item ->
            val link = item.selectFirst("h1 a[rel=bookmark][href]") ?: return@mapNotNull null
            val key = Site.link(doc.location(), link.attr("href"))?.let(Site::destination)
                ?.takeIf { it.kind == PageKind.Article } ?: return@mapNotNull null
            val title = link.text().ifBlank { link.attr("title").trim() }
            if (title.isEmpty()) return@mapNotNull null
            Entry(key, title, item.selectFirst(".description p")?.text().orEmpty(),
                item.selectFirst(".photo .date")?.text().orEmpty(),
                image = item.selectFirst(".photo img[src]")?.absUrl("src")?.takeIf { it.startsWith("https://") })
        }.distinctBy { it.key } else doc.select("article.post").mapNotNull { item ->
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
        if (entries.isEmpty()) {
            val empty = doc.selectFirst(".search-box .s-count dd")?.text() == "0" ||
                Regex("ничего не найдено|нет результатов|поиск не дал", RegexOption.IGNORE_CASE).containsMatchIn(doc.text())
            if (search == null || !empty) return null
            return Page.Listing("Поиск новостей", emptyList(), null, emptyMessage = "Ничего не найдено")
        }
        val index = Regex("""/page/(\d+)/?$""").find(page.encodedPath)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val next = doc.select("a[rel=next], .page-nav a").mapNotNull { anchor ->
            Site.link(doc.location(), anchor.attr("href"))
        }.firstOrNull { it.encodedPath.trimEnd('/').endsWith("/page/" + (index + 1)) }?.let {
            if (search != null && !it.queryParameterNames.contains("s")) {
                it.newBuilder().addEncodedQueryParameter("s", search.removePrefix("s=")).build()
            } else it
        }
        val term = doc.selectFirst(".search-box .heading dd")?.text()?.takeIf { it.isNotBlank() }
        val title = if (term != null) "Поиск · $term" else doc.title().removeSuffix(" - 4PDA").ifBlank { "Новости" }
        return Page.Listing(title, entries, next?.let { PageKey(PageKind.Feed, it.toString()) })
    }

    private fun article(doc: Document): Page.Reader? {
        val container = doc.selectFirst("div.article:has(.article-header), article:has(h1)") ?: return null
        val title = container.selectFirst("h1")?.text()?.takeIf { it.isNotBlank() } ?: return null
        val body = container.clone()
        body.select("h1, form, button, iframe").remove()
        val comments = doc.selectFirst(".comment-box .comment-list")
        body.select(".comment-list, .article-meta-comment").remove()
        val article = articleNumber(doc.location())
        val allowed = viewer != null && article != null && doc.commentForm(article) != null
        val ratings = if (viewer != null && article != null) doc.newsRatings(article) else emptyMap()
        val replies = mutableMapOf<String, String>()
        val likes = mutableSetOf<String>()
        val rows = comments?.select("li > div[id^=comment-]").orEmpty()
        ratings["0"]?.let { rating ->
            val actions = body.appendElement("div").addClass("news-actions")
            val label = "Нравится · ${rating.count}"
            val base = Site.link(doc.location(), doc.location())
            if (rating.allowed && base != null) {
                likes.add("0")
                actions.appendElement("a").attr("href", base.newBuilder().setQueryParameter("fp_like", "0").build().toString()).text(label)
            } else actions.appendElement("small").text(label)
        }
        if (comments != null && comments.hasText()) {
            val section = body.appendElement("section").attr("id", "comments")
            section.appendElement("h2").text("Комментарии")
            if (rows.isEmpty()) section.appendChild(comments.clone())
            for (row in rows) {
                val text = row.selectFirst(".content") ?: continue
                val item = section.appendElement("section").addClass("news-comment")
                val parent = row.parent()?.parent()?.parent()?.takeIf { it.tagName() == "li" }?.selectFirst(".nickname")?.text()
                if (parent != null) item.addClass("comment-reply")
                val header = item.appendElement("header")
                val author = row.selectFirst(".nickname")?.text().orEmpty()
                val profile = row.selectFirst(".comment-avatar[href]")?.absUrl("href")
                if (profile != null) header.appendElement("a").attr("href", profile).text(author)
                else header.appendElement("b").text(author)
                if (parent != null) header.appendText(" → $parent")
                header.appendElement("small").text(row.select(".date").text())
                item.appendChild(text.clone())
                val id = row.id().removePrefix("comment-")
                if (!id.matches(Regex("[1-9][0-9]{0,17}"))) continue
                val actions = item.appendElement("div").addClass("news-actions")
                val base = Site.link(doc.location(), doc.location()) ?: continue
                fun button(parameter: String, label: String) {
                    actions.appendElement("a").attr("href", base.newBuilder().setQueryParameter(parameter, id).build().toString()).text(label)
                }
                if (allowed && row.selectFirst("[data-comment=$id][data-callfn=commentform_move]") != null) {
                    replies[id] = author
                    button("fp_reply", "Ответить")
                }
                ratings[id]?.let { rating ->
                    if (rating.allowed) {
                        likes.add(id)
                        button("fp_like", "Нравится · ${rating.count}")
                    } else actions.appendElement("small").text("Нравится · ${rating.count}")
                }
            }
        }
        body.select("img[src]").attr("loading","lazy")
        return Page.Reader(title, cleanPageHtml(body.html(), doc.location()), comments = rows.size,
            canComment = allowed, replies = replies, likeTargets = likes,
            articleLikes = ratings["0"]?.count, canLike = ratings["0"]?.allowed == true)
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
        val signaturePosts = mutableSetOf<String>()
        val topicUrl = forumHome.newBuilder().addQueryParameter("showtopic", topicId(key.url)).build()
        val authors = mutableMapOf<String, String>()
        val votable = mutableSetOf<String>()
        val reputationLinks = mutableListOf<ReputationAction>()
        val forums = doc.select("#navstrip a[href], .ipb-nav a[href], .breadcrumbs a[href]").mapNotNull {
            Site.link(doc.location(), it.attr("href"))?.let(Site::destination)?.takeIf { link -> link.kind == PageKind.Forum }
        }
        val forum = forums.lastOrNull()
        val votesAllowed = viewer != null && forums.none { Site.link(it.url, it.url)?.queryParameter("showforum") == "10" }
        for (post in posts) {
            val section = body.appendElement("section").addClass("forum-post")
            val row = post.closest("[data-post]") ?: post.parents().firstOrNull {
                it.selectFirst(".post_nick, .post_date") != null && it.select(".post_body").size == 1
            }
            val id = post.id().removePrefix("post-main-").takeIf { it.matches(Regex("""\d{1,15}""")) }
                ?: row?.attr("data-post")?.takeIf { it.matches(Regex("""\d{1,15}""")) }
            if (id != null) section.attr("id", "entry$id")
            val header = section.appendElement("header").addClass("post-header")
            val metadata = header.appendElement("div").addClass("post-meta")
            val authorHeader = row?.selectFirst(".post_header") ?: row
            val author = metadata.addPostAuthor(authorHeader, doc.location())
            if (id != null && authorHeader != null && author.member != null) {
                reputationLinks += reputationActions(authorHeader, doc.location(), viewer, id, author.member)
            }
            val signature = post.children().firstOrNull { it.`is`(".signature, .post_signature") }
                ?: row?.select(".signature, .post_signature")?.firstOrNull { it.closest(".post_body") == null }
            val message = post.clone()
            message.select("[id]").removeAttr("id")
            message.children().filter { it.`is`(".signature, .post_signature") }.forEach(Element::remove)
            for (block in message.select(".post-block:has(> .block-body)").asReversed()) {
                val label = block.children().firstOrNull { it.hasClass("block-title") }
                val content = block.children().first { it.hasClass("block-body") }
                when {
                    block.hasClass("spoil") -> {
                        val details = Element("details")
                        details.appendElement("summary").text(label?.text().orEmpty().ifBlank { "Спойлер" })
                        content.childNodesCopy().forEach(details::appendChild)
                        block.replaceWith(details)
                    }
                    block.hasClass("quote") -> {
                        block.tagName("blockquote")
                        label?.tagName("header")
                    }
                    block.hasClass("code") && content.selectFirst("pre") == null -> {
                        val code = content.wholeText()
                        content.empty().tagName("pre").appendElement("code").text(code)
                    }
                }
            }
            if (id != null) {
                header.appendElement("a").addClass("post-menu").attr("aria-label", "Действия с сообщением")
                    .attr("href", topicUrl.newBuilder().setQueryParameter(POST_MENU_PARAMETER, id).build().toString()).text("⋮")
                if (row?.select("a[href]")?.any { link ->
                    validPostLink(doc.location(), link.attr("href"))?.let {
                        it.queryParameter("p") == id &&
                            (it.queryParameter("do") == "edit_post" || it.queryParameter("CODE") == "08")
                    } == true
                } == true) editablePosts.add(id)
            }
            val sizes = message.select("span[style]").mapNotNull { span ->
                val size = postFontSize.find(span.attr("style")) ?: return@mapNotNull null
                val value = size.groupValues[1].toFloatOrNull() ?: return@mapNotNull null
                val pixels = if (size.groupValues[2].equals("pt", true)) value * 4 / 3 else value
                when {
                    pixels >= 23 -> span to "post-size-heading"
                    pixels >= 18 -> span to "post-size-large"
                    pixels <= 13 -> span to "post-size-small"
                    else -> null
                }
            }
            val editNotes = message.select(".edit, .post-edit-reason")
            message.select("[class]").removeAttr("class")
            sizes.forEach { (span, style) -> span.addClass(style) }
            editNotes.addClass("post-edit-note")
            section.appendChild(message.addClass("post-text"))
            signature?.let { postSignature(it, doc.location()) }?.let { footer ->
                section.appendChild(footer)
                if (id != null) signaturePosts.add(id)
            }
            if (id != null && forum != null) {
                val actions = section.appendElement("div").addClass("post-actions")
                fun action(parameter: String, label: String) {
                    val link = topicUrl.newBuilder().addQueryParameter(parameter, id).build()
                    actions.appendElement("a").attr("href", link.toString()).text(label)
                }
                if (author.name.isNotBlank()) {
                    authors[id] = author.name
                    action("fp_nick", "Ник")
                    if (votesAllowed && author.member != null && author.member != viewer) {
                        votable.add(id)
                        action("fp_down", "Плохо")
                        action("fp_up", "Хорошо")
                    }
                }
                action(POST_QUOTE_PARAMETER, "Цитировать")
            }
            section.select("img[src]").attr("loading", "lazy")
        }
        val pager = forumPager(doc, PageKind.Topic)
        val files = posts.select("a[href]").mapNotNull { anchor ->
            attachmentLink(doc.location(), anchor.attr("href"), anchor.text())?.url?.toString()
        }.distinct()
        return Page.Reader(
            title,
            cleanPageHtml(body.html(), doc.location()),
            pager?.previous ?: neighbor(doc, PageKind.Topic, false),
            pager?.next ?: neighbor(doc, PageKind.Topic, true),
            doc.selectFirst(".pagination .pagecurrent")?.text(),
            pager,
            postTarget(key.url) ?: postTarget(doc.location()),
            forum,
            files,
            doc.select("a[title$=читает][href]").mapNotNull { reader ->
                val profile = Site.link(doc.location(), reader.attr("href"))?.let(Site::destination)
                    ?.takeIf { it.kind == PageKind.Profile } ?: return@mapNotNull null
                Entry(profile, reader.text())
            }.distinctBy(Entry::key),
            editablePosts = editablePosts,
            signaturePosts = signaturePosts,
            authors = authors, votable = votable, reputationActions = reputationLinks,
        )
    }

    private fun rules(doc: Document): Page.Reader? {
        val content = doc.selectFirst(".tablepad, .postcolor") ?: return null
        val title = doc.selectFirst(".maintitle")?.text().orEmpty().ifBlank { "Правила форума" }
        return Page.Reader(title, cleanPageHtml(content.html(), doc.location()))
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

}

internal fun cleanPageHtml(html: String, base: String): String = Jsoup.clean(
    html,
    base,
    Safelist.relaxed()
        .addTags("section", "header", "footer", "details", "summary", "s")
        .addAttributes("section", "id", "class")
        .addAttributes("header", "class")
        .addAttributes("footer", "class")
        .addAttributes("img", "loading")
        .addAttributes("span", "class")
        .addAttributes("div", "class")
        .addAttributes("a", "class", "aria-label")
        .removeProtocols("img", "src", "http")
        .addEnforcedAttribute("a", "rel", "noreferrer"),
)

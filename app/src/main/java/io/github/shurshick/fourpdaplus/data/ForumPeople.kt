package io.github.shurshick.fourpdaplus.data

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

data class ReputationEvent(
    val user: Entry?,
    val source: String,
    val sourcePage: PageKey?,
    val reason: String,
    val date: String,
    val icon: String?,
    val iconDescription: String,
)

internal fun mentionsAt(offset: Int): PageKey {
    val url = forumHome.newBuilder().addQueryParameter("act", "mentions")
    if (offset > 0) url.addQueryParameter("st", offset.toString())
    return PageKey(PageKind.Mentions, url.build().toString())
}

internal fun reputationPage(id: String, outgoing: Boolean = false, oldest: Boolean = false, offset: Int = 0): PageKey {
    val url = forumHome.newBuilder().addQueryParameter("act", "rep").addQueryParameter("view", "history")
        .addQueryParameter("mid", id).addQueryParameter("mode", if (outgoing) "from" else "to")
    if (oldest) url.addQueryParameter("order", "asc")
    if (offset > 0) url.addQueryParameter("st", offset.toString())
    return PageKey(PageKind.Reputation, url.build().toString())
}

internal fun parseMentions(doc: Document): Page.Listing? {
    val current = Site.link(doc.location(), doc.location())?.let(Site::destination)
    if (current?.kind != PageKind.Mentions || doc.selectFirst("form#auth, .errorwrap") != null) return null
    val rows = doc.select(".topic_title_post")
    val entries = forumPostEntries(doc, ".topic_title_post", markUnread = true)
    val empty = Regex("нет (?:новых )?упоминаний|упоминаний нет|вас не упоминали|вас ещё не упоминали|нет данных для отображения",
        RegexOption.IGNORE_CASE).containsMatchIn(doc.text())
    val emptyNotice = doc.select("b").any { it.ownText().removeSuffix(".").equals("У вас тут ничего нет", ignoreCase = true) }
    if (entries.isEmpty() && (rows.isNotEmpty() || !(empty || emptyNotice))) return null
    val pager = forumPager(doc, PageKind.Mentions) { Site.destination(it)?.kind == PageKind.Mentions }
    return Page.Listing("Упоминания", entries, pager?.next, pager, "Упоминаний пока нет")
}

internal fun forumPostEntries(doc: Document, headers: String, markUnread: Boolean = false): List<Entry> =
    doc.select(headers).mapNotNull { header ->
        val link = header.selectFirst("a[href*=showtopic][href*=p=]") ?: return@mapNotNull null
        val key = link.destination(doc)?.takeIf { it.kind == PageKind.Topic } ?: return@mapNotNull null
        val row = header.nextElementSibling() ?: return@mapNotNull null
        val body = row.selectFirst(".post_body") ?: header.parent()?.takeIf {
            it.select(headers).size == 1
        }?.selectFirst(".post_body") ?: return@mapNotNull null
        val author = row.selectFirst(".post_nick a[href*=showuser]")?.ownText().orEmpty()
        val date = row.selectFirst(".post_date")?.text().orEmpty()
        Entry(
            key, link.text(), body.text().take(480),
            listOf(author, date).filter(String::isNotBlank).joinToString(" · "),
            unread = markUnread && !header.hasClass("read") && !row.hasClass("read"),
        )
    }.distinctBy(Entry::key)

internal fun parseLeaders(doc: Document): Page.Listing? {
    val rows = doc.select(".borderwrap:has(table.ipbtable)").flatMap { group ->
        val name = group.selectFirst(".maintitle")?.text().orEmpty()
        group.select("table.ipbtable tr:has(td.row1)").mapNotNull { row ->
            val tds = row.select("td.row1")
            val link = tds.firstOrNull()?.selectFirst("a[href*=showuser]") ?: return@mapNotNull null
            val key = link.destination(doc)?.takeIf { it.kind == PageKind.Profile } ?: return@mapNotNull null
            val sectionsCell = tds.getOrNull(1)
            val sections = sectionsCell?.select("option[value]:not([value=-1])").orEmpty()
                .joinToString(", ") { it.text() }.ifBlank { sectionsCell?.ownText().orEmpty() }
            Entry(key, link.text(), sections, category = name)
        }
    }.distinctBy(Entry::key)
    return if (rows.isEmpty()) null else Page.Listing("Администрация форума", rows, null)
}

internal fun parseReputation(doc: Document): Page.Reputation? {
    val current = Site.link(doc.location(), doc.location()) ?: return null
    if (Site.destination(current)?.kind != PageKind.Reputation || doc.selectFirst("form#auth, .errorwrap") != null) return null
    val header = doc.selectFirst(".maintitle:contains(репутац)") ?: return null
    val table = header.closest(".borderwrap")?.selectFirst("table.ipbtable") ?: return null
    val rows = table.select("tr:has(td)")
    val events = rows.mapNotNull { row ->
        val cells = row.children()
        if (cells.size < 5) return@mapNotNull null
        val author = cells[0].selectFirst("a[href*=showuser]")
        val profile = author?.destination(doc)?.takeIf { it.kind == PageKind.Profile }
        val icon = cells[3].selectFirst("img[src]")
        ReputationEvent(
            profile?.let { Entry(it, author.text()) },
            cells[1].text(),
            cells[1].selectFirst("a[href]")?.destination(doc)?.takeIf { it.kind == PageKind.Topic || it.kind == PageKind.Article },
            cells[2].text(),
            cells[4].text(),
            icon?.absUrl("src")?.takeIf { it.startsWith("https://") },
            icon?.attr("alt")?.ifBlank { icon.attr("title") }.orEmpty().ifBlank { "Знак оценки" },
        )
    }
    if (events.isEmpty() && rows.isEmpty()) return null
    val pager = forumPager(doc, PageKind.Reputation) { url ->
        Site.destination(url)?.kind == PageKind.Reputation && url.queryParameter("mid") == current.queryParameter("mid") &&
            (url.queryParameter("mode") == "from") == (current.queryParameter("mode") == "from") &&
            (url.queryParameter("order") == "asc") == (current.queryParameter("order") == "asc")
    }
    return Page.Reputation(header.text(), events, pager)
}

private fun Element.destination(doc: Document): PageKey? =
    Site.link(doc.location(), attr("href"))?.let(Site::destination)

package io.github.shurshick.fourpdaplus.data

import okhttp3.HttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

internal val deviceTypes = mapOf(
    "phones" to "Смартфоны", "pad" to "Планшеты", "ebook" to "Электронные книги", "smartwatch" to "Умные часы",
)

internal fun deviceDestination(url: HttpUrl): PageKey? {
    val parts = url.pathSegments.drop(1).dropLastWhile { it.isEmpty() }
    val root = Site.HOME + "devdb/"
    if (parts.isEmpty()) return PageKey(PageKind.Devices, root)
    if (parts.any { !it.matches(Regex("""[\w.-]+""")) }) return null
    if (parts.first() !in deviceTypes) {
        if (parts.size != 1 || parts.first() in listOf("compare", "search")) return null
        return PageKey(PageKind.Device, root + parts.first())
    }
    val path = parts.dropLastWhile { it == "all" }
    if (path.size > 2 || path.last() == "select") return null
    return PageKey(PageKind.Devices, root + path.joinToString("/") + "/all")
}

internal fun deviceList(doc: Document): Page.Listing? {
    val page = Site.link(doc.location(), doc.location()) ?: return null
    val type = page.pathSegments.getOrNull(1) ?: return null
    val brands = page.pathSegments.getOrNull(2) in listOf(null, "", "all")
    val rows = if (brands) doc.select(".word-list li a[href]") else doc.select("#device-brand-items-list .box-holder")
    val entries = rows.mapNotNull { row ->
        val anchor = if (brands) row else row.selectFirst("a[title][href]") ?: return@mapNotNull null
        val link = Site.link(doc.location(), anchor.attr("href"))?.let(Site::destination) ?: return@mapNotNull null
        if (brands) {
            if (link.kind != PageKind.Devices || !link.url.startsWith(Site.HOME + "devdb/$type/") ||
                link.url == Site.HOME + "devdb/$type/all") return@mapNotNull null
            val label = row.text()
            val count = Regex("""\s*\((\d+)\)$""").find(label)
            Entry(link, label.removeSuffix(count?.value.orEmpty()), metadata = count?.groupValues?.get(1).orEmpty())
        } else {
            if (link.kind != PageKind.Device) return@mapNotNull null
            val summary = row.select(".specifications-row dd").eachText().distinct().joinToString(" · ")
            Entry(link, anchor.attr("title").trim(), summary,
                image = row.selectFirst("img[src]")?.absUrl("src")?.takeIf { it.startsWith("https://") })
        }
    }.filter { it.title.isNotBlank() }.distinctBy { it.key }
    if (entries.isEmpty()) return null
    val title = if (brands) deviceTypes[type] else doc.selectFirst("h1.product-name")?.text()
    return Page.Listing(title ?: doc.title().substringBefore(" - "), entries, null)
}

internal fun deviceCard(doc: Document): Page.Reader? {
    val name = doc.selectFirst("h1.product-name")?.text()?.takeIf(String::isNotBlank) ?: return null
    val root = Element("div").addClass("device")
    val overview = root.appendElement("div").addClass("overview")
    val gallery = doc.select("#specification .item-gallery a[href]")
    gallery.firstOrNull()?.selectFirst("img[src]")?.let { overview.appendChild(it.clone()) }
    fun specs(parent: Element, source: Element) {
        for (row in source.select(".specifications-row")) {
            val value = row.selectFirst("dd")?.text()?.takeIf(String::isNotBlank) ?: continue
            val item = parent.appendElement("div").addClass("spec")
            item.appendElement("span").text(row.selectFirst("dt")?.text().orEmpty().trimEnd(':'))
            item.appendElement("b").text(value)
        }
    }
    doc.selectFirst("#specification .item-info")?.let { specs(overview.appendElement("div"), it) }
    fun group(label: String): Element = root.appendElement("details").apply { appendElement("summary").text(label) }
    for ((id, title) in mapOf("discussions" to "Обсуждения", "firmware" to "Прошивки",
        "reviews" to "Публикации", "prices" to "Предложения и цены")) {
        val links = doc.select("#$id .content a[href]").mapNotNull { a ->
            val key = Site.link(doc.location(), a.attr("href"))?.let(Site::destination) ?: return@mapNotNull null
            if (key.kind !in listOf(PageKind.Topic, PageKind.Article) || a.text().isBlank()) return@mapNotNull null
            key.url to a.text()
        }.distinctBy { it.first }
        if (links.isEmpty()) continue
        val container = group("$title · "+links.size)
        links.forEach { (url, text) -> container.appendElement("p").appendElement("a").attr("href", url).text(text) }
    }
    val reviews = doc.select("#comments .reviews > li:has(.text-box)")
    if (reviews.isNotEmpty()) {
        val holder = group("Отзывы · "+reviews.size)
        reviews.chunked(20).forEachIndexed { index, batch ->
            val page = if (reviews.size <= 20) holder else holder.appendElement("details").apply {
                val start = index * 20 + 1
                appendElement("summary").text(if (batch.size == 1) "Отзыв $start" else "Отзывы $start–${start + batch.lastIndex}")
            }
            batch.forEach { page.appendReview(it) }
        }
    }
    if (gallery.isNotEmpty()) {
        val holder = group("Фотографии")
        for (a in gallery) {
            val image = a.absUrl("href").takeIf { it.startsWith("https://") } ?: continue
            holder.appendElement("a").attr("href", image).appendElement("img").attr("src", image).attr("loading","lazy").attr("alt", name)
        }
    }
    for (block in doc.select("#specification .content .specifications-list:has(.specifications-row)")) {
        val title = block.selectFirst("h3")?.text() ?: continue
        specs(group(title), block)
    }
    if (root.select(".spec").none { it.closest(".user-review") == null }) return null
    return Page.Reader(name, cleanPageHtml(root.html(), doc.location()))
}

private fun Element.appendReview(review: Element) {
    val item = appendElement("section").addClass("user-review")
    review.selectFirst(".name a")?.let { item.appendChild(it.clone()) }
    val rating = review.selectFirst(".rating .num")?.text()?.toIntOrNull()?.let { "$it/10" }
    val info = listOfNotNull(rating, review.selectFirst(".rating .text")?.text(), review.selectFirst(".date")?.text())
        .filter(String::isNotBlank)
    item.appendElement("small").text("  " + info.joinToString(" · "))
    val text = review.selectFirst(".text-box .w-toggle")?.takeIf { it.hasText() } ?: review.selectFirst(".text-box")
    item.appendElement("p").text(text?.text().orEmpty())
    val scores = review.select(".reviews-list > li").mapNotNull { row ->
        val label = row.selectFirst(".name")?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val score = row.selectFirst(".line")?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        label to score
    }
    if (scores.isEmpty()) return
    val details = item.appendElement("details")
    details.appendElement("summary").text("Оценки автора")
    for ((label, score) in scores) {
        val row = details.appendElement("div").addClass("spec")
        row.appendElement("span").text(label)
        row.appendElement("b").text(score)
    }
}

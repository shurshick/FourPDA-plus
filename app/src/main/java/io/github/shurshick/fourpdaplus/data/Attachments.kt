package io.github.shurshick.fourpdaplus.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup

internal data class Attachment(
    val url: HttpUrl,
    val name: String,
    val size: String = "",
    val post: PageKey? = null,
)

internal fun attachmentIndex(topic: String): String = Site.HOME +
    "forum/index.php?act=attach&code=showtopic&tid=$topic"

internal fun attachmentLink(base: String, href: String, label: String): Attachment? {
    val url = Site.link(base, href) ?: return null
    val path = url.pathSegments
    if (path.size < 4 || path.take(3) != listOf("forum", "dl", "post") || path[3].toLongOrNull()?.let { it > 0 } != true) {
        return null
    }
    val filename = label.ifBlank { path.getOrNull(4).orEmpty() }.ifBlank { "Вложение-${path[3]}" }
    return Attachment(url, filename)
}

internal fun parseAttachments(page: HtmlPage): List<Attachment>? {
    val doc = Jsoup.parse(page.html, page.url)
    val files = doc.select("a[href]").mapNotNull { link ->
        val href = link.attr("href")
        if (!href.contains("/dl/post/")) return@mapNotNull null
        val file = attachmentLink(page.url, href, link.text()) ?: return@mapNotNull null
        val cells = link.closest("tr")?.children()
        val size = cells?.getOrNull(2)?.text().orEmpty()
        val postLink = cells?.getOrNull(3)?.selectFirst("a[href]")?.attr("href").orEmpty()
        return@mapNotNull file.copy(
            size = size,
            post = Site.link(page.url, postLink)?.let(Site::destination)?.takeIf { it.kind == PageKind.Topic },
        )
    }.distinctBy { it.url.pathSegments[3] }
    if (files.isNotEmpty()) return files

    val heading = doc.selectFirst(".maintitle, h1")?.text().orEmpty()
    val title = doc.title()
    if ("прикрепл" in heading.lowercase() || "прикрепл" in title.lowercase()) return emptyList()
    return null
}

internal fun topicId(url: String): String? =
    url.toHttpUrlOrNull()?.queryParameter("showtopic")?.takeIf { it.toLongOrNull()?.let { id -> id > 0 } == true }

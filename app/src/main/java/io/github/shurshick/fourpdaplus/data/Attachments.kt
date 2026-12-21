package io.github.shurshick.fourpdaplus.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.jsoup.parser.StreamParser
import java.io.FilterReader
import java.io.Reader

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

internal sealed interface AttachmentListResult {
    data class Ready(val files: List<Attachment>) : AttachmentListResult
    data class Failed(val failure: LoadFailure) : AttachmentListResult
}

internal fun parseAttachments(page: HtmlPage): List<Attachment>? =
    parseAttachments(page.html.reader(), page.url)

internal fun parseAttachments(input: Reader, url: String): List<Attachment>? =
    StreamParser(Parser.htmlParser()).parse(BoundedIndexReader(input), url).use { reader ->
        val files = linkedMapOf<String, Attachment>()
        val query = "tr, a[href*=/dl/post/]:not(tr a)"
        var sawAttachment = false
        while (true) {
            val element = reader.selectNext(query) ?: break
            if (element.tagName() == "tr") {
                for (link in element.select("a[href*=/dl/post/]")) {
                    val file = indexFile(url, link) ?: continue
                    files.putIfAbsent(file.url.pathSegments[3], file)
                    sawAttachment = true
                }
            } else {
                val file = indexFile(url, element)
                if (file != null) {
                    files.putIfAbsent(file.url.pathSegments[3], file)
                    sawAttachment = true
                }
            }
            element.remove()
        }
        if (sawAttachment) return@use files.values.toList()
        val doc = reader.document()
        val title = doc.selectFirst(".maintitle, h1")?.text().orEmpty() + " " + doc.title()
        if (title.contains("прикрепл", ignoreCase = true)) emptyList() else null
    }

private fun indexFile(base: String, link: Element): Attachment? {
    val file = attachmentLink(base, link.attr("href"), link.text()) ?: return null
    val cells = link.closest("tr")?.children()
    val post = cells?.getOrNull(3)?.selectFirst("a[href]")?.attr("href").orEmpty()
    return file.copy(
        size = cells?.getOrNull(2)?.text().orEmpty(),
        post = Site.link(base, post)?.let(Site::destination)?.takeIf { it.kind == PageKind.Topic },
    )
}

internal class AttachmentIndexTooLarge : java.io.IOException()

private class BoundedIndexReader(input: Reader) : FilterReader(input) {
    private var remaining = 32 * 1024 * 1024

    override fun markSupported() = false

    override fun read(buffer: CharArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0) return read()
        val read = super.read(buffer, offset, minOf(remaining, length))
        if (read > 0) remaining -= read
        return read
    }

    override fun read(): Int {
        val char = super.read()
        if (char >= 0 && remaining-- <= 0) throw AttachmentIndexTooLarge()
        return char
    }
}

internal fun topicId(url: String): String? =
    url.toHttpUrlOrNull()?.queryParameter("showtopic")?.takeIf { it.toLongOrNull()?.let { id -> id > 0 } == true }

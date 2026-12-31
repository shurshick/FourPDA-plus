package io.github.shurshick.fourpdaplus.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.DocumentType
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

internal val PageKind.canExportReader: Boolean
    get() = this == PageKind.Topic || this == PageKind.Article || this == PageKind.Rules || this == PageKind.Device

internal fun readerFileName(page: Page.Reader): String {
    val title = page.title.replace(Regex("""[<>:"/\\|?*\p{C}]"""), " ")
        .replace(Regex("""\s+"""), " ").take(64).trim(' ', '.').ifBlank { "Страница 4PDA" }
    val number = page.pager?.page ?: page.pageNumber?.toIntOrNull()
    return if (number == null) "$title.html" else "$title - стр. $number.html"
}

internal fun readerExportHtml(key: PageKey, page: Page.Reader): String {
    require(key.kind.canExportReader)
    val source = readerSource(key, page)
    val document = Jsoup.parseBodyFragment(page.html, source.toString())
    document.prependChild(DocumentType("html", "", ""))
    document.selectFirst("html")?.attr("lang", "ru")
    document.outputSettings().prettyPrint(false)
    document.title(page.title)
    document.head().prependElement("meta").attr("charset", "utf-8")
    document.head().appendElement("meta").attr("name", "viewport").attr("content", "width=device-width, initial-scale=1")
    document.head().appendElement("meta").attr("name", "referrer").attr("content", "no-referrer")
    document.head().appendElement("meta").attr("http-equiv", "Content-Security-Policy")
        .attr("content", "default-src 'none'; style-src 'unsafe-inline'; form-action 'none'; base-uri 'none'")
    document.head().appendElement("style").appendText(
        """
        :root { color-scheme: light dark; --post-surface: Canvas; --post-header: #eaf0f7;
          --post-line: #ccd6e2; --post-muted: #465469; --post-quote: #6b788b }
        @media (prefers-color-scheme: dark) {
          :root { --post-header: #222d3c; --post-line: #40516a; --post-muted: #becbdc; --post-quote: #8493a7 }
        }
        body { max-width: 72ch; margin: auto; padding: 1rem; font: 1rem/1.55 system-ui, sans-serif; overflow-wrap: anywhere }
        h1 { font-size: 1.45rem; line-height: 1.25; margin: 0 0 .45rem }
        nav { margin-bottom: .9rem }
        $TOPIC_POST_STYLES
        blockquote, details { margin: .4rem 0; padding: .3rem .65rem; border-inline-start: .18rem solid }
        summary { cursor: pointer }
        pre { white-space: pre-wrap }
        table { display: block; max-width: 100%; overflow-x: auto }
        """.trimIndent(),
    )
    // Reader markup is already cleaned by the page parser. Drop app-only menus.
    document.select("a.post-menu, .post-actions, .news-actions, .post-avatar img").remove()
    for (image in document.select("img")) {
        val label = image.attr("alt").ifBlank { "Изображение" }
        val url = image.absUrl("src").takeIf { it.startsWith("https://") }
        val existing = image.closest("a[href]")
        if (existing != null || url == null) image.before(TextNode(label))
        else image.before(Element("a").attr("href", url).attr("rel", "noreferrer").text(label))
        image.remove()
    }
    document.body().prependElement("nav").appendElement("a")
        .attr("href", source.toString()).attr("rel", "noreferrer").text("Открыть на 4PDA")
    document.body().prependElement("h1").text(page.title)
    return document.outerHtml()
}

private fun readerSource(key: PageKey, page: Page.Reader): HttpUrl {
    val source = requireNotNull(Site.link(key.url, key.url))
    if (key.kind != PageKind.Topic) {
        return if (key.kind == PageKind.Rules) forumHome.newBuilder().addQueryParameter("act", "boardrules").build()
        else source.newBuilder().query(null).fragment(null).build()
    }
    val currentPage = page.pager?.let { it.key(it.page) }?.let { Site.link(it.url, it.url) }
    return forumHome.newBuilder().addQueryParameter("showtopic", topicId(key.url)).apply {
        val offset = (currentPage ?: source).queryParameter("st")
        if (offset?.toIntOrNull()?.let { it > 0 } == true) addQueryParameter("st", offset)
        val target = page.target ?: postTarget(key.url)
        if (target?.isNotBlank() == true && target.all(Char::isDigit)) fragment("entry$target")
    }.build()
}

internal suspend fun writeReaderExport(resolver: ContentResolver, uri: Uri, key: PageKey, page: Page.Reader?) {
    withContext(Dispatchers.IO) {
        var written = false
        try {
            if (page == null) throw IOException("The page to export is no longer available")
            val html = readerExportHtml(key, page)
            ensureActive()
            val output = resolver.openOutputStream(uri, "wt") ?: throw IOException("Missing export destination")
            output.bufferedWriter(Charsets.UTF_8).use { it.write(html) }
            written = true
        } finally {
            if (!written) {
                val deleted = runCatching { DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)
                if (!deleted) Log.w("FourPda", "Could not remove an incomplete page export")
            }
        }
    }
}

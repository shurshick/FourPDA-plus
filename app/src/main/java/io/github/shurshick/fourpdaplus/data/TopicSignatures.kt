package io.github.shurshick.fourpdaplus.data

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

internal fun postSignature(source: Element, base: String): Element? {
    val body = Jsoup.parseBodyFragment(cleanPageHtml(source.html(), base), base).body()
    if (!body.hasText() && body.selectFirst("img[src]") == null) return null
    val footer = Element("footer").addClass("post-signature")
    footer.appendElement("small").text("Подпись")
    body.select("[class]").removeAttr("class")
    body.select("img[src]").attr("loading", "lazy")
    body.childNodesCopy().forEach(footer.appendElement("div")::appendChild)
    return footer
}

internal fun mergeTopicSignatures(page: Page.Reader, desktop: HtmlPage): Page.Reader {
    val signatures = Jsoup.parse(desktop.html, desktop.url).select("[data-post] .signature")
    if (signatures.isEmpty()) return page
    val body = Jsoup.parseBodyFragment(page.html, desktop.url).body()
    var changed = false
    for (source in signatures) {
        val id = source.closest("[data-post]")?.attr("data-post") ?: continue
        val post = body.getElementById("entry$id") ?: continue
        if (post.children().any { it.hasClass("post-signature") }) continue
        val footer = postSignature(source, desktop.url) ?: continue
        post.appendChild(footer)
        changed = true
    }
    return if (changed) page.copy(html = body.html()) else page
}

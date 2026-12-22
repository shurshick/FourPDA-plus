package io.github.shurshick.fourpdaplus.data

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

internal fun postSignature(source: Element, base: String): Element? {
    val body = Jsoup.parseBodyFragment(cleanPageHtml(source.html(), base), base).body()
    if (!body.hasText() && body.selectFirst("img[src]") == null) return null
    val footer = Element("footer").addClass("post-signature")
    val detail = footer.appendElement("details")
    detail.appendElement("summary").text("Подпись автора")
    body.select("[class]").removeAttr("class")
    body.select("img[src]").attr("loading", "lazy")
    body.childNodesCopy().forEach(detail.appendElement("div")::appendChild)
    return footer
}

internal fun mergeTopicSignatures(page: Page.Reader, desktop: HtmlPage): Page.Reader {
    val signatures = Jsoup.parse(desktop.html, desktop.url).select("[data-post] .signature")
    if (signatures.isEmpty()) return page
    val body = Jsoup.parseBodyFragment(page.html, desktop.url).body()
    val signedPosts = page.signaturePosts.toMutableSet()
    for (source in signatures) {
        val id = source.closest("[data-post]")?.attr("data-post") ?: continue
        val post = body.getElementById("entry$id") ?: continue
        if (post.children().any { it.hasClass("post-signature") }) continue
        val footer = postSignature(source, desktop.url) ?: continue
        val actions = post.children().firstOrNull { it.hasClass("post-actions") }
        if (actions == null) post.appendChild(footer) else actions.before(footer)
        signedPosts.add(id)
    }
    return if (signedPosts != page.signaturePosts) page.copy(html = body.html(), signaturePosts = signedPosts) else page
}

package io.github.shurshick.fourpdaplus.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities

private val previewTag = Regex("""\[(/?)(b|i|u|s|quote|spoiler|code|url|img)([= \t][^\]\r\n]*)?]""", RegexOption.IGNORE_CASE)
private val quoteAuthor = Regex("""(?:^|\s)name="([^"]*)"""")
private val previewElements = mapOf(
    "b" to "strong", "i" to "em", "u" to "u", "s" to "s",
    "quote" to "blockquote", "spoiler" to "details", "code" to "pre",
)

internal fun bbCodePreview(text: String): String {
    val active = ArrayDeque<String>()
    val out = StringBuilder()
    var start = 0
    for (match in previewTag.findAll(text)) {
        if (match.range.first < start) continue
        out.append(Entities.escape(text.substring(start, match.range.first)))
        start = match.range.last + 1
        val name = match.groupValues[2].lowercase()
        val closing = match.groupValues[1].isNotEmpty()
        val argument = match.groupValues[3]
        val tag = previewElements[name]
        when {
            active.lastOrNull() == "pre" && !(closing && tag == "pre") -> out.append(Entities.escape(match.value))
            tag == null && !closing -> {
                val end = text.indexOf("[/$name]", start, ignoreCase = true)
                val value = if (end >= 0) text.substring(start, end).trim() else ""
                val rawUrl = argument.takeIf { it.startsWith('=') }?.substring(1)?.trim('"') ?: value
                val url = rawUrl.toHttpUrlOrNull()?.takeIf {
                    it.username.isEmpty() && it.password.isEmpty() && (name != "img" || it.isHttps)
                }
                if (url == null || end < 0) {
                    out.append(Entities.escape(match.value))
                } else {
                    val element = if (name == "img") {
                        Element("img").attr("src", url.toString()).attr("alt", "Изображение").attr("loading", "lazy")
                    } else {
                        Element("a").attr("href", url.toString()).text(value.ifBlank { url.host })
                    }
                    out.append(element.outerHtml())
                    start = end + name.length + 3
                }
            }
            tag != null && !closing -> {
                out.append("<$tag>")
                if (name == "spoiler") {
                    out.append("<summary>${Entities.escape(argument.removePrefix("=").ifBlank { "Спойлер" })}</summary>")
                }
                if (name == "quote") {
                    val author = quoteAuthor.find(argument)?.groupValues?.get(1) ?: argument.removePrefix("=").trim()
                    if (author.isNotBlank()) out.append("<strong>${Entities.escape(author)}</strong>")
                }
                active.addLast(tag)
            }
            tag != null && active.lastOrNull() == tag -> {
                active.removeLast()
                out.append("</$tag>")
            }
            else -> out.append(Entities.escape(match.value))
        }
    }
    out.append(Entities.escape(text.substring(start)))
    while (active.isNotEmpty()) out.append("</${active.removeLast()}>")
    return """<div class="editor-preview">$out</div>"""
}

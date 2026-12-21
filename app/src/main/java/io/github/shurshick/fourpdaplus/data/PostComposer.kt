package io.github.shurshick.fourpdaplus.data

import android.content.ContentResolver
import android.net.Uri
import java.io.IOException
import java.nio.charset.Charset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import org.jsoup.Jsoup
import org.jsoup.nodes.Entities

internal enum class PostMode { Reply, Quote, Edit, NewTopic }

internal data class ComposerTarget(val mode: PostMode, val forum: String, val topic: String?, val post: String?) {
    val draftKey = "${mode.name}/$forum/${topic.orEmpty()}/${post.orEmpty()}"
}

internal data class PostForm(
    val action: HttpUrl,
    val source: HttpUrl,
    val hidden: List<Pair<String, String>>,
    val textField: String,
    val titleField: String?,
    val title: String,
    val text: String,
    val reasonField: String?,
    val reason: String,
    val signature: Boolean?,
    val emoticons: Boolean?,
    val fileField: String?,
)

internal data class PostFile(val uri: Uri, val name: String, val mime: String, val size: Long?)

internal class PostComposer(private val http: SiteHttp) {
    suspend fun load(target: ComposerTarget): PostForm {
        val url = if (target.mode == PostMode.Edit) findEditForm(target) else forumHome.newBuilder()
            .addQueryParameter("act", "post")
            .addQueryParameter("f", target.forum)
            .apply {
                when (target.mode) {
                    PostMode.NewTopic -> addQueryParameter("CODE", "00")
                    PostMode.Reply -> addQueryParameter("do", "reply_post")
                    PostMode.Quote -> {
                        addQueryParameter("CODE", "02")
                        addQueryParameter("qpid", target.post)
                    }
                    PostMode.Edit -> Unit
                }
                target.topic?.let { addQueryParameter("t", it) }
            }.build()
        val html = http.get(url.toString()).requirePage()
        return withContext(Dispatchers.Default) {
            parsePostForm(html) ?: throw FavoritesFailure(LoadFailure(FailureReason.Forbidden, html.millis))
        }
    }

    private suspend fun findEditForm(target: ComposerTarget): HttpUrl {
        val targetPost = requireNotNull(target.post)
        val url = forumHome.newBuilder().addQueryParameter("showtopic", target.topic)
            .addQueryParameter("view", "findpost").addQueryParameter("p", targetPost).build()
        val html = http.get(url.toString()).requirePage()
        return withContext(Dispatchers.Default) {
            val doc = Jsoup.parse(html.html, html.url)
            doc.select("a[href]").firstNotNullOfOrNull { link ->
                validPostLink(html.url, link.attr("href"))?.takeIf {
                    it.queryParameter("p") == targetPost &&
                        (it.queryParameter("do") == "edit_post" || it.queryParameter("CODE") == "08")
                }
            } ?: throw FavoritesFailure(LoadFailure(FailureReason.Forbidden, html.millis))
        }
    }

    suspend fun submit(target: ComposerTarget, form: PostForm, body: RequestBody): PageKey {
        val result = http.submit(form.action.toString(), body, form.source.toString()).requirePage()
        return withContext(Dispatchers.Default) {
            val doc = Jsoup.parse(result.html, result.url)
            val topic = Site.link(result.url, result.url)?.let(Site::destination)
                ?.takeIf { it.kind == PageKind.Topic && (target.topic == null || topicId(it.url) == target.topic) }
            if (topic == null || doc.selectFirst(".errorwrap, .error-message, form#postingform") != null ||
                doc.selectFirst(".post_body") == null
            ) throw FavoritesFailure(LoadFailure(FailureReason.Unexpected, result.millis))
            topic
        }
    }
}

internal fun parsePostForm(html: HtmlPage): PostForm? {
    val doc = Jsoup.parse(html.html, html.url)
    val form = doc.selectFirst("form#postingform[method=post]") ?: return null
    val source = Site.link(html.url, html.url) ?: return null
    val text = form.select("textarea[name]").firstOrNull { it.attr("name").equals("post", true) } ?: return null
    val title = form.selectFirst("input[name=TopicTitle], input[name=topic_title]")
    val reason = form.selectFirst("[name=post_edit_reason]")
    val sig = form.selectFirst("input[name=enablesig]")
    val emo = form.selectFirst("input[name=enableemo]")
    val fields = form.select("input[type=hidden][name]:not([disabled])").map { it.attr("name") to it.attr("value") }
    val command = fields.firstOrNull { it.first.equals("act", true) }?.second
    val action = source.resolve(form.attr("action"))?.takeIf {
        Site.allowed(it) && it.encodedPath == forumHome.encodedPath &&
            (command.equals("post", true) || it.queryParameter("act").equals("post", true))
    } ?: return null
    if (fields.none { it.first == "auth_key" && it.second.isNotBlank() }) return null
    val file = if (form.attr("enctype").equals("multipart/form-data", true)) {
        form.selectFirst("input[type=file][name]:not([disabled])")?.attr("name")
    } else null
    return PostForm(action, source, fields, text.attr("name"), title?.attr("name"), title?.`val`().orEmpty(),
        text.wholeText(), reason?.attr("name"), reason?.`val`().orEmpty(),
        sig?.hasAttr("checked"), emo?.hasAttr("checked"), file)
}

internal fun postBody(
    form: PostForm,
    text: String,
    title: String,
    reason: String,
    signature: Boolean,
    emoticons: Boolean,
    resolver: ContentResolver,
    file: PostFile?,
): RequestBody {
    val editable = setOfNotNull(form.textField, form.titleField, form.reasonField, "enablesig", "enableemo")
    val values = form.hidden.filterNot { it.first in editable }.toMutableList()
    values += form.textField to text
    form.titleField?.let { values += it to title }
    form.reasonField?.let { values += it to reason }
    if (signature) values += "enablesig" to "yes"
    if (emoticons) values += "enableemo" to "yes"
    if (file != null && form.fileField != null) {
        return MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            values.forEach { (name, value) -> addFormDataPart(name, value) }
            val part = object : RequestBody() {
                override fun contentType(): MediaType? = file.mime.toMediaTypeOrNull()
                override fun contentLength(): Long = file.size ?: -1L
                override fun isOneShot(): Boolean = true
                override fun writeTo(sink: BufferedSink) {
                    val stream = resolver.openInputStream(file.uri) ?: throw IOException("Source unavailable")
                    stream.source().use { sink.writeAll(it) }
                }
            }
            addFormDataPart(form.fileField, safeFilename(file.name), part)
        }.build()
    }
    return FormBody.Builder(Charset.forName("windows-1251")).apply {
        values.forEach { (name, value) ->
            require(Charset.forName("windows-1251").newEncoder().canEncode(value))
            add(name, value)
        }
    }.build()
}

internal fun validPostLink(base: String, href: String): HttpUrl? = Site.link(base, href)?.takeIf {
    Site.allowed(it) && it.encodedPath == forumHome.encodedPath && it.queryParameter("act").equals("post", true)
}

private fun FetchResult.requirePage(): HtmlPage = when (this) {
    is FetchResult.Ok -> page
    is FetchResult.Failed -> throw FavoritesFailure(failure)
}

internal fun bbCodePreview(text: String): String {
    val expression = Regex("""\[(\/?)(b|i|u|s|quote|spoiler|code|url|img)(?:=([^\]\r\n]{0,256}))?]""", RegexOption.IGNORE_CASE)
    val tags = mapOf("b" to "strong", "i" to "em", "u" to "u", "s" to "s", "quote" to "blockquote",
        "spoiler" to "details", "code" to "pre")
    val active = ArrayDeque<String>()
    val out = StringBuilder()
    var start = 0
    for (match in expression.findAll(text)) {
        out.append(Entities.escape(text.substring(start, match.range.first)))
        start = match.range.last + 1
        val name = match.groupValues[2].lowercase()
        val closing = match.groupValues[1].isNotEmpty()
        val tag = tags[name]
        if (tag == null || (active.lastOrNull() == "pre" && !(closing && tag == "pre"))) {
            out.append(Entities.escape(match.value))
        } else if (!closing) {
            out.append("<$tag>")
            if (name == "spoiler") out.append("<summary>${Entities.escape(match.groupValues[3].ifBlank { "Спойлер" })}</summary>")
            active.addLast(tag)
        } else if (active.lastOrNull() == tag) {
            active.removeLast()
            out.append("</$tag>")
        } else out.append(Entities.escape(match.value))
    }
    out.append(Entities.escape(text.substring(start)))
    while (active.isNotEmpty()) out.append("</${active.removeLast()}>")
    return out.toString()
}

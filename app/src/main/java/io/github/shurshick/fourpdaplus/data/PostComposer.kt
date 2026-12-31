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
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

internal enum class PostMode { Reply, Quote, Edit, NewTopic }

internal data class ComposerTarget(val mode: PostMode, val forum: String, val topic: String?, val post: String?, val nick: String? = null, val selectionQuote: String? = null) {
    val draftKey = "${mode.name}/$forum/${topic.orEmpty()}/${post.orEmpty()}"
}

internal fun selectedQuote(post: String, author: String, text: String): String {
    require(post.toLongOrNull()?.let { it > 0 } == true && text.isNotBlank())
    val clean = author.filterNot { it in "[]\"\n\r" }.trim()
    val name = if (clean.isBlank()) "" else " name=\"$clean\""
    val body = text.trim().replace("[", "［")
    return "[quote$name post=\"$post\"]\n$body\n[/quote]\n\n"
}

internal fun addressedReply(body: String, nickname: String): String {
    val name = nickname.replace(Regex("""[\[\]\r\n]"""), "").trim()
    if (name.isBlank()) return body
    val address = "[b]$name[/b], "
    if (body.trimEnd().endsWith(address.trimEnd())) return body
    return body + (if (body.isEmpty() || body.endsWith('\n')) "" else "\n") + address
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

internal data class PublishedFile(val id: String, val name: String) {
    fun bbCode(spoiler: Boolean): String {
        val tag = "[attachment=$id:$name]"
        return if (spoiler) "[spoiler]$tag[/spoiler]" else tag
    }
}

internal fun publishedFiles(html: String): List<PublishedFile> {
    val items = Regex("""add_current_item\(\s*'([1-9][0-9]{0,17})',\s*'([^'\r\n]{1,512})',\s*'[^']*',\s*'[^']*'\s*\)""",
        RegexOption.IGNORE_CASE)
    return items.findAll(html).mapNotNull { match ->
        val name = org.jsoup.parser.Parser.unescapeEntities(match.groupValues[2], false)
        if (name.any { it in "[]\r\n" } || name.isBlank()) null else PublishedFile(match.groupValues[1], name)
    }.distinctBy { it.id }.toList()
}

internal class PostComposer(private val http: SiteHttp) {
    suspend fun load(target: ComposerTarget, fillQuote: Boolean = true): PostForm {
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
        val form = withContext(Dispatchers.Default) {
            parsePostForm(html) ?: throw FavoritesFailure(LoadFailure(FailureReason.Forbidden, html.millis))
        }
        if (!fillQuote || target.mode != PostMode.Quote || form.text.isNotBlank()) return form

        val post = requireNotNull(target.post)
        val postUrl = forumHome.newBuilder().addQueryParameter("showtopic", target.topic)
            .addQueryParameter("view", "findpost").addQueryParameter("p", post).build()
        val content = http.get(postUrl.toString()).requirePage()
        val quote = withContext(Dispatchers.Default) { quoteForumPost(content, post) }
            ?: throw FavoritesFailure(LoadFailure(FailureReason.Unexpected, content.millis))
        return form.copy(text = quote)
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

    suspend fun currentFiles(target: ComposerTarget): List<PublishedFile>? {
        val id = target.post?.takeIf { target.mode == PostMode.Edit && it.toLongOrNull()?.let { n -> n > 0 } == true }
            ?: return null
        val url = forumHome.newBuilder().addQueryParameter("act", "attach")
            .addQueryParameter("code", "attach_upload_show").addQueryParameter("attach_rel_id", id).build()
        val result = http.get(url.toString()) as? FetchResult.Ok ?: return null
        return withContext(Dispatchers.Default) {
            val doc = Jsoup.parse(result.page.html)
            val returned = Site.link(result.page.url, result.page.url)
            if (returned != url || doc.selectFirst(".errorwrap, form#auth, .msgbox.error") != null) null
            else publishedFiles(result.page.html).takeIf { files ->
                files.isNotEmpty() || ("iframe_on_un_load(" in result.page.html &&
                    "add_current_item(" !in result.page.html && "error_msg" !in result.page.html)
            }
        }
    }

    suspend fun removePublished(
        target: ComposerTarget, file: PublishedFile, active: () -> Boolean,
    ): List<PublishedFile>? {
        if (target.mode != PostMode.Edit || !active()) return null
        val post = target.post?.takeIf { it.toLongOrNull()?.let { n -> n > 0 } == true } ?: return null
        if (currentFiles(target)?.contains(file) != true || !active()) return null
        val endpoint = forumHome.newBuilder().addQueryParameter("act", "attach")
            .addQueryParameter("code", "attach_upload_remove").addQueryParameter("attach_rel_id", post)
            .addQueryParameter("attach_id", file.id).build()
        if (!http.sendChange(endpoint, forumHome) || !active()) return null
        return currentFiles(target)?.takeIf { rows -> active() && rows.none { it.id == file.id } }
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

internal fun Element.postAuthorName(): String {
    val profile = selectFirst("a[href*=showuser]")
    return select(".dropdown > a, a[data-av]").firstNotNullOfOrNull { anchor ->
        anchor.ownText().takeIf(String::isNotBlank)
    } ?: profile?.ownText()?.takeIf { it.isNotBlank() && it != "Профиль" } ?: ownText()
}

internal fun quoteForumPost(html: HtmlPage, postId: String): String? {
    val post = Jsoup.parse(html.html, html.url).getElementById("post-main-$postId") ?: return null
    val header = post.parents().firstOrNull { it.selectFirst(".post_nick, .post_date") != null }
    val author = header?.selectFirst(".post_nick")?.postAuthorName().orEmpty()
        .replace(Regex("""["\[\]\r\n]"""), "").trim()
    val date = header?.selectFirst(".post_date")?.text()?.substringBefore('|')?.trim().orEmpty()
        .replace(Regex("""["\[\]\r\n]"""), "")
    val body = post.clone()
    body.select("script, style, form").remove()
    body.select("p, blockquote, li, .block-title, .block-body").forEach { it.after(TextNode("\n")) }
    val text = body.wholeText().trim().replace(Regex("""(?i)\[(/?quote)(?=[=\s\]])""")) { "［${it.groupValues[1]}" }
    val nameAttribute = if (author.isNotBlank()) " name=\"$author\"" else ""
    val dateAttribute = if (date.isNotBlank()) " date=\"$date\"" else ""
    return "[quote${nameAttribute}${dateAttribute} post=\"$postId\"]\n$text\n[/quote]\n\n"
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

internal fun PostFile.streamBody(resolver: ContentResolver, progress: (Int) -> Unit = {}): RequestBody {
    val file = this
    return object : RequestBody() {
        override fun contentType(): MediaType? = file.mime.toMediaTypeOrNull()
        override fun contentLength(): Long = file.size ?: -1L
        override fun isOneShot(): Boolean = true
        override fun writeTo(sink: BufferedSink) {
            val stream = try {
                resolver.openInputStream(file.uri)
            } catch (error: SecurityException) {
                throw IOException("Source unavailable", error)
            } ?: throw IOException("Source unavailable")
            stream.source().use { source ->
                val buffer = okio.Buffer()
                var sent = 0L
                var last = -1
                val total = file.size
                while (true) {
                    val count = source.read(buffer, 64L * 1024)
                    if (count < 0) break
                    sent += count
                    sink.write(buffer, count)
                    if (total != null && total > 0) {
                        val percent = (100.0 * sent / total).toInt().coerceIn(0, 100)
                        if (last != percent) progress(percent)
                        last = percent
                    }
                }
                if (sent == 0L || (total != null && total >= 0 && sent != total)) throw IOException("File size changed")
            }
        }
    }
}

internal fun postBody(
    form: PostForm,
    text: String,
    title: String,
    reason: String,
    signature: Boolean,
    emoticons: Boolean,
    resolver: ContentResolver,
    files: List<PostFile>,
    progress: (Int, Int) -> Unit = { _, _ -> },
): RequestBody {
    val editable = setOfNotNull(form.textField, form.titleField, form.reasonField, "enablesig", "enableemo")
    val values = form.hidden.filterNot { it.first in editable }.toMutableList()
    values += form.textField to text
    form.titleField?.let { values += it to title }
    form.reasonField?.let { values += it to reason }
    if (signature) values += "enablesig" to "yes"
    if (emoticons) values += "enableemo" to "yes"
    require(files.isEmpty() || form.fileField != null)
    require(files.size <= 1 || form.fileField?.endsWith("[]") == true)
    if (files.isNotEmpty() && form.fileField != null) {
        return MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            values.forEach { (name, value) -> addFormDataPart(name, value) }
            files.forEachIndexed { index, file ->
                addFormDataPart(form.fileField, safeFilename(file.name), file.streamBody(resolver) { progress(index, it) })
            }
        }.build()
    }
    return encodePostFields(values)
}

internal fun encodePostFields(values: List<Pair<String, String>>): FormBody {
    // All fields must share a charset, including the BBCode, title and edit reason.
    val legacy = Charset.forName("windows-1251")
    val encoder = legacy.newEncoder()
    val charset = if (values.all { encoder.canEncode(it.second) }) legacy else Charsets.UTF_8
    return FormBody.Builder(charset).apply {
        values.forEach { (name, value) -> add(name, value) }
    }.build()
}

internal fun validPostLink(base: String, href: String): HttpUrl? = Site.link(base, href)?.takeIf {
    Site.allowed(it) && it.encodedPath == forumHome.encodedPath && it.queryParameter("act").equals("post", true)
}

private fun FetchResult.requirePage(): HtmlPage = when (this) {
    is FetchResult.Ok -> page
    is FetchResult.Failed -> throw FavoritesFailure(failure)
}

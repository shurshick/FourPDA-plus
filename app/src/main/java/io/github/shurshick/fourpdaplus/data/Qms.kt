package io.github.shurshick.fourpdaplus.data

import android.content.ContentResolver
import okhttp3.MultipartBody
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.safety.Safelist

internal fun qmsPage(member: String? = null, thread: String? = null): PageKey {
    val url = forumHome.newBuilder().addQueryParameter("act", "qms")
    member?.let { url.addQueryParameter("mid", it) }
    thread?.let { url.addQueryParameter("t", it) }
    return PageKey(PageKind.Qms, url.build().toString())
}

internal fun qmsThreadUrl(url: String): Boolean = url.toHttpUrlOrNull()?.queryParameter("t") != null

internal fun qmsDestination(url: HttpUrl): PageKey? {
    val member = url.queryParameter("mid")
    val thread = url.queryParameter("t")
    if (member != null && member.toLongOrNull()?.let { it > 0 } != true) return null
    if (thread != null && (member == null || thread.toLongOrNull()?.let { it > 0 } != true)) return null
    return qmsPage(member, thread)
}

data class QmsMessage(val id: String, val text: String, val outgoing: Boolean, val fileIds: Set<String> = emptySet())

internal suspend fun qmsChatPage(http: SiteHttp, url: HttpUrl): FetchResult =
    http.submit(url.toString(), FormBody.Builder().add("xhr", "body").build(), qmsPage(url.queryParameter("mid")).url)

internal fun qmsUploadBody(file: PostFile, resolver: ContentResolver, check: Boolean, progress: (Int) -> Unit): MultipartBody {
    val name = safeFilename(file.name)
    return MultipartBody.Builder().setType(MultipartBody.FORM)
        .addFormDataPart("FILE_UPLOAD", name, file.streamBody(resolver, progress))
        .addFormDataPart("name", name).addFormDataPart("code", if (check) "check" else "upload")
        .addFormDataPart("relType", "MSG").addFormDataPart("index", "1").build()
}

internal fun qmsUploadResult(raw: String): String? {
    val parts = raw.trim().trim('\u0003').split('\u0002')
    val id = parts.first()
    return id.takeIf { it == "0" || (it.matches(Regex("[1-9][0-9]{0,18}")) &&
        parts.size >= 3 && parts[1].isNotBlank()) }
}

internal fun FormBody.Builder.withMedia(ids: List<String>): FormBody.Builder = apply {
    require(ids.all { it.matches(Regex("[1-9][0-9]{0,18}")) })
    if (ids.isNotEmpty()) add("attaches", ids.distinct().joinToString(","))
}

internal suspend fun sendQmsMessage(http: SiteHttp, key: PageKey, text: String, ids: List<String> = emptyList()): FetchResult {
    val url = Site.link(key.url, key.url)?.takeIf { Site.destination(it)?.kind == PageKind.Qms }
        ?: return FetchResult.Failed(LoadFailure(FailureReason.Unexpected, 0))
    val member = url.queryParameter("mid") ?: return FetchResult.Failed(LoadFailure(FailureReason.Unexpected, 0))
    val thread = url.queryParameter("t") ?: return FetchResult.Failed(LoadFailure(FailureReason.Unexpected, 0))
    val target = forumHome.newBuilder().addQueryParameter("act", "qms-xhr").build()
    val body = FormBody.Builder().add("action", "send-message").add("mid", member)
        .add("t", thread).add("message", text).withMedia(ids).build()
    return http.submit(target.toString(), body, key.url)
}

internal suspend fun createQmsThread(http: SiteHttp, key: PageKey, recipient: String, title: String, text: String, ids: List<String> = emptyList()): PageKey? {
    val url = Site.link(key.url, key.url)?.takeIf { Site.destination(it)?.kind == PageKind.Qms } ?: return null
    val member = url.queryParameter("mid") ?: return null
    if (url.queryParameter("t") != null) return null
    val target = url.newBuilder().setQueryParameter("xhr", "body").setQueryParameter("do", "1").build()
    val body = FormBody.Builder().add("action", "create-thread").add("username", recipient)
        .add("title", title).add("message", text).withMedia(ids).build()
    val response = http.submit(target.toString(), body, key.url) as? FetchResult.Ok ?: return null
    val doc = Jsoup.parse(response.page.html, response.page.url)
    if (doc.selectFirst(".form-error, .msgbox.error, form#auth") != null) return null
    val form = doc.selectFirst("form:has(input[name=mid]):has(input[name=t])") ?: return null
    if (form.selectFirst("input[name=mid]")?.attr("value") != member) return null
    val thread = form.selectFirst("input[name=t]")?.attr("value")?.takeIf { it.toLongOrNull()?.let { id -> id > 0 } == true }
    return thread?.let { qmsPage(member, it) }
}

internal fun parseQms(doc: Document): Page? {
    val url = Site.link(doc.location(), doc.location()) ?: return null
    if (Site.destination(url)?.kind != PageKind.Qms || doc.selectFirst("form#auth, .errorwrap, .msgbox.error, .form-error") != null) return null
    val member = url.queryParameter("mid")
    val thread = url.queryParameter("t")
    if (member != null && thread != null) return parseQmsChat(doc)
    val container = doc.select(".list-group").takeIf { it.isNotEmpty() } ?: return null
    val entries = container.select("a.list-group-item[href]").mapNotNull { item ->
        val link = Site.link(doc.location(), item.attr("href")) ?: return@mapNotNull null
        val key = Site.destination(link)?.takeIf { it.kind == PageKind.Qms } ?: return@mapNotNull null
        val targetThread = link.queryParameter("t")
        if (member == null && (targetThread != null || link.queryParameter("mid") == null)) return@mapNotNull null
        if (member != null && (targetThread == null || link.queryParameter("mid") != member)) return@mapNotNull null
        val badge = item.selectFirst(".bage")
        val name = if (targetThread == null) item.selectFirst("img[title]")?.attr("title").orEmpty()
            else item.selectFirst("strong")?.text().orEmpty().ifBlank { item.ownText() }
        if (name.isBlank()) return@mapNotNull null
        val unread = if (targetThread == null) badge?.text().orEmpty().trim(' ', '(', ')').toIntOrNull() ?: 0
            else Regex("""\(\s*\d+\s*/\s*(\d+)\s*\)\s*$""").find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val title = if (targetThread == null) name else name.replace(Regex("""\s*\(\d+(?:\s*/\s*\d+)?\)\s*$"""), "")
        val timestamp = item.selectFirst("time, .date")?.text().orEmpty()
        Entry(key, title, image = if (targetThread != null) null else item.selectFirst("img[src]")?.let {
            Site.link(doc.location(), it.attr("src"))?.takeIf(Site::allowed)?.toString()
        }, metadata = if (targetThread == null) timestamp else badge?.text().orEmpty().ifBlank { timestamp },
            summary = if (unread > 0) "Новых сообщений: $unread" else "", unread = unread > 0, unreadCount = unread)
    }.distinctBy(Entry::key)
    val partner = member?.let { id ->
        doc.select(".nav a[href*=showuser]").firstOrNull { link ->
            Site.link(doc.location(), link.attr("href"))?.queryParameter("showuser") == id
        }?.text()?.takeIf(String::isNotBlank)
    }
    val canStart = doc.selectFirst("form:has(input[name=action][value=create-thread]):has([name=title]):has([name=message])") != null
    return Page.Listing(
        partner ?: if (member == null) "QMS" else "Диалоги QMS", entries, null,
        emptyMessage = if (member == null) "Контактов пока нет" else "Диалогов пока нет",
        qmsRecipient = partner?.takeIf { canStart },
        removableThreads = doc.select("input[name^=thread-id]:not([disabled])").map {
            it.attr("name").substringAfter('[').substringBefore(']')
        }.toSet(),
    )
}

private fun parseQmsChat(doc: Document): Page.QmsChat? {
    val top = doc.selectFirst("#thread-inside-top") ?: return null
    val elements = top.parent()?.children().orEmpty()
    val output = Element("div")
    val messages = mutableListOf<QmsMessage>()
    val past = elements.dropWhile { it != top }.drop(1).takeWhile { it.id() != "thread-inside-bottom" }
    for (row in past) {
        if (row.hasClass("date")) {
            output.appendElement("p").addClass("qms-date").text(row.text())
            continue
        }
        if (!row.hasClass("list-group-item")) continue
        val content = row.selectFirst(".msg-content") ?: continue
        val id = row.selectFirst("input[name^=message-id]:not([disabled])")?.attr("name")?.substringAfter('[')?.substringBefore(']')
        val outgoing = row.hasClass("our-message")
        val ids = content.select("a[href], img[src]").mapNotNull { item ->
            val link = item.attr(if (item.tagName() == "img") "src" else "href")
            attachmentLink(doc.location(), link, "")?.url?.pathSegments?.getOrNull(3)
        }.toSet()
        messages.add(QmsMessage(id.orEmpty(), content.text(), outgoing, ids))
        val section = output.appendElement("section").attr("id", "entry${messages.size}").addClass("qms-message")
        if (outgoing) section.addClass("qms-sent")
        val header = section.appendElement("header")
        header.appendElement("span").text(
            row.selectFirst("strong")?.text().orEmpty().ifBlank { if (outgoing) "Вы" else "Собеседник" },
        )
        row.selectFirst(".time")?.ownText()?.takeIf(String::isNotBlank)?.let { time ->
            header.appendElement("small").text(time)
        }
        val message = content.clone()
        message.select("[id], [class]").removeAttr("id").removeAttr("class")
        message.select("img[src]").forEach { image ->
            val url = image.absUrl("src")
            if (!url.startsWith("https://")) image.remove()
            else {
                val host = url.toHttpUrlOrNull()?.host.orEmpty()
                if (host != "4pda.to" && !host.endsWith(".4pda.to") && !host.endsWith(".4pda.ws")) {
                    val link = Element("a").attr("href", url).text("Открыть изображение")
                    image.replaceWith(link)
                }
            }
        }
        section.appendChild(message)
    }
    if (messages.isEmpty()) output.appendElement("p").text("Сообщений пока нет")
    val html = Jsoup.clean(output.html(), doc.location(), Safelist.relaxed()
                .addTags("section", "header").addAttributes("section", "id", "class").addAttributes("p", "class")
        .removeProtocols("img", "src", "http"))
    val title = doc.selectFirst(".navbar-title, .nav-text")?.text().orEmpty().ifBlank { "Диалог QMS" }
    val files = output.select("a[href], img[src]").mapNotNull { node ->
        val source = if (node.tagName() == "img") "src" else "href"
        attachmentLink(doc.location(), node.attr(source), "")?.url?.toString()
    }.distinct()
    val reader = Page.Reader(title, html, target = messages.size.takeIf { it > 0 }?.toString(), pageFiles = files)
    return Page.QmsChat(reader, messages, doc.selectFirst("textarea[name=message]") != null)
}

internal data class QmsRemoval(val id: String, val label: String, val thread: Boolean)

internal fun Page.removableItems(): List<QmsRemoval> = when (this) {
    is Page.Listing -> entries.mapNotNull { item ->
        val url = Site.link(item.key.url, item.key.url) ?: return@mapNotNull null
        val id = url.queryParameter("t") ?: return@mapNotNull null
        if (item.key.kind != PageKind.Qms || id !in removableThreads) return@mapNotNull null
        QmsRemoval(id, item.title, true)
    }
    is Page.QmsChat -> messages.mapNotNull { msg ->
        if ((msg.id.toLongOrNull() ?: 0) <= 0) return@mapNotNull null
        val who = if (msg.outgoing) "Вы" else "Собеседник"
        QmsRemoval(msg.id, "$who · " + msg.text.ifBlank { "Вложение №${msg.id}" }.take(200), false)
    }
    else -> emptyList()
}

internal fun qmsRemovalRequest(key: PageKey, item: QmsRemoval): Pair<String, FormBody>? {
    if (key.kind != PageKind.Qms || !item.id.matches(Regex("[1-9][0-9]{0,18}"))) return null
    val current = Site.link(key.url, key.url) ?: return null
    if (Site.destination(current) != key) return null
    val mid = current.queryParameter("mid") ?: return null
    val thread = current.queryParameter("t")
    if (item.thread != (thread == null)) return null
    val target = current.newBuilder().addQueryParameter("xhr", "body").addQueryParameter("do", "1").build()
    val body = FormBody.Builder().add("message", "")
    if (thread == null) {
        body.add("action", "delete-threads").add("thread-id[${item.id}]", item.id).add("title", "")
    } else {
        body.add("act", "qms").add("mid", mid).add("t", thread).add("xhr", "body").add("do", "1")
            .add("action", "delete-messages").add("message-id[${item.id}]", item.id)
            .add("forward-messages-username", "").add("forward-thread-username", "")
    }
    return target.toString() to body.build()
}

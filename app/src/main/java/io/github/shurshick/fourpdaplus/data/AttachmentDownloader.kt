package io.github.shurshick.fourpdaplus.data

import java.io.IOException
import java.io.OutputStream
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

internal data class TransferProgress(val bytes: Long, val total: Long?)
internal enum class DownloadProblem { Challenge, Unavailable, Http, Redirect, WrongContent, Timeout, Interrupted, Storage }

internal class DownloadException(val problem: DownloadProblem, val status: Int? = null) : IOException()

internal class AttachmentDownloader(
    client: OkHttpClient = OkHttpClient(),
    private val allowOrigin: (HttpUrl) -> Boolean = ::attachmentOrigin,
) {
    private val transport = client.newBuilder()
        .followRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    suspend fun <T> download(
        attachment: Attachment,
        progress: (TransferProgress) -> Unit = {},
        trace: NetworkTrace? = null,
        save: (String, String, (OutputStream) -> Unit) -> T,
    ): T = withContext(Dispatchers.IO) {
        var url = attachment.url
        val started = TimeSource.Monotonic.markNow()
        repeat(6) {
            ensureActive()
            if (!allowOrigin(url)) {
                trace?.rejectedHost(url.host)
                throw DownloadException(DownloadProblem.Redirect)
            }
            val request = Request.Builder().url(url)
                .header("User-Agent", SITE_USER_AGENT)
                .header("Accept-Encoding", "identity")
                .tag(NetworkTrace::class.java, trace)
                .build()
            val remaining = 20_000 - started.elapsedNow().inWholeMilliseconds
            if (remaining <= 0) throw DownloadException(DownloadProblem.Timeout)
            val call = transport.newCall(request)
            val deadline = launch {
                delay(remaining)
                call.cancel()
            }
            val cancel = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    call.cancel()
                }
            }
            try {
                call.execute().use { response ->
                    deadline.cancel()
                    val code = response.code
                    when {
                        response.header("cf-mitigated").equals("challenge", ignoreCase = true) ->
                            throw DownloadException(DownloadProblem.Challenge, code)
                        code in listOf(301, 302, 303, 307, 308) -> {
                            url = response.header("Location")?.let(url::resolve)
                                ?: throw DownloadException(DownloadProblem.Redirect, code)
                        }
                        code in listOf(401, 403, 404, 410) ->
                            throw DownloadException(DownloadProblem.Unavailable, code)
                        code != 200 -> throw DownloadException(DownloadProblem.Http, code)
                        else -> {
                            val mime = response.body.contentType()
                            if (mime?.subtype in listOf("html", "xhtml+xml", "problem+json") ||
                                mime?.type == "multipart" || response.header("Content-Range") != null
                            ) {
                                throw DownloadException(DownloadProblem.WrongContent, code)
                            }
                            val size = response.body.contentLength().takeIf { it >= 0 }
                            val source = response.body.byteStream()
                            val prefix = source.readPrefix()
                            val beginning = prefix.toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n').lowercase()
                            if (prefix.isEmpty() || listOf("<!doctype html", "<html", "<head", "<body").any(beginning::startsWith)) {
                                throw DownloadException(DownloadProblem.WrongContent, code)
                            }
                            if (attachment.name.endsWith(".zip", ignoreCase = true) && !prefix.startsWithZip()) {
                                throw DownloadException(DownloadProblem.WrongContent, code)
                            }
                            progress(TransferProgress(0, size))
                            return@withContext save(safeFilename(attachment.name), mime?.let { "${it.type}/${it.subtype}" }
                                ?: "application/octet-stream") { output ->
                                val buffer = ByteArray(64 * 1024)
                                var count = prefix.size.toLong()
                                var last = TimeSource.Monotonic.markNow()
                                output.write(prefix)
                                progress(TransferProgress(count, size))
                                while (true) {
                                    ensureActive()
                                    val read = source.read(buffer)
                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                    count += read
                                    if (last.elapsedNow().inWholeMilliseconds >= 150) {
                                        progress(TransferProgress(count, size))
                                        last = TimeSource.Monotonic.markNow()
                                    }
                                }
                                if (size != null && count != size) throw ProtocolException("Incomplete body")
                                ensureActive()
                                progress(TransferProgress(count, size))
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                ensureActive()
                if (e is DownloadException) throw e
                val reason = if (e is SocketTimeoutException || call.isCanceled()) {
                    DownloadProblem.Timeout
                } else DownloadProblem.Interrupted
                throw DownloadException(reason)
            } finally {
                deadline.cancel()
                cancel.cancel()
            }
        }
        throw DownloadException(DownloadProblem.Redirect)
    }
}

internal fun safeFilename(label: String): String = label
    .map { if (it.isISOControl() || it in "\\/:*?\"<>|") '_' else it }.joinToString("")
    .take(140).trim(' ', '.').ifBlank { "Вложение" }

private fun attachmentOrigin(url: HttpUrl): Boolean = url.isHttps && url.port == 443 &&
    url.username.isEmpty() && url.password.isEmpty() &&
    (url.host == "4pda.to" || url.host.endsWith(".4pda.to") || url.host.endsWith(".4pda.ws"))

private fun ByteArray.startsWithZip(): Boolean = size >= 4 &&
    this[0] == 0x50.toByte() && this[1] == 0x4b.toByte() &&
    (this[2] to this[3]) in listOf(3.toByte() to 4.toByte(), 5.toByte() to 6.toByte(), 7.toByte() to 8.toByte())

private fun java.io.InputStream.readPrefix(): ByteArray {
    val prefix = ByteArray(1024)
    var size = 0
    while (size < prefix.size) {
        val read = read(prefix, size, prefix.size - size)
        if (read < 0) break
        size += read
    }
    return prefix.copyOf(size)
}

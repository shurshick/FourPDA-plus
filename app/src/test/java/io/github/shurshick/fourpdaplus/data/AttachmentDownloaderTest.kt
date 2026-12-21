package io.github.shurshick.fourpdaplus.data

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentDownloaderTest {
    @Test
    fun readsPublicAttachmentRowsAndPostLink() {
        val url = attachmentIndex("123")
        val files = requireNotNull(parseAttachments(HtmlPage(url, """
            <table><tr id="42"><td>Файл</td>
            <td><a href="/forum/dl/post/42/test.zip">Архив.zip</a></td>
            <td>12 КБ</td><td><a href="/forum/index.php?showtopic=123&amp;view=findpost&amp;p=31">Пост</a></td>
            </tr></table>
        """.trimIndent(), 0)))
        assertEquals("Архив.zip", files.single().name)
        assertEquals("12 КБ", files.single().size)
        assertEquals("31", files.single().post?.url?.substringAfter("&p="))
        assertNull(attachmentLink(url, "https://example.org/forum/dl/post/42/test.zip", "Архив"))
        assertNull(attachmentLink(url, "/forum/dl/post/dummy/test.zip", "Архив"))
    }

    @Test
    fun followsOneRedirectAndStreamsZipByteForByte() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "/signed").build())
            server.enqueue(zipResponse())
            var progress = TransferProgress(0, null)
            val bytes = downloader(server).download(file(server), { progress = it }) { name, mime, write ->
                assertEquals("test.zip", name)
                assertEquals("application/zip", mime)
                ByteArrayOutputStream().apply(write).toByteArray()
            }
            assertArrayEquals(zip, bytes)
            assertEquals(zip.size.toLong(), progress.bytes)
            assertEquals(progress.bytes, progress.total)
            assertEquals("/file", server.takeRequest().url.encodedPath)
            assertEquals("/signed", server.takeRequest().url.encodedPath)
        }
    }

    @Test
    fun refusesOtherOriginsAndPagesInsteadOfFiles() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val downloader = downloader(server)
            val file = file(server)
            server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "https://example.org/").build())
            server.enqueue(MockResponse.Builder().code(404).build())
            server.enqueue(MockResponse.Builder().code(403).addHeader("cf-mitigated", "challenge").build())
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "application/zip")
                .body("<html><body>Войдите в аккаунт</body></html>").build())

            val errors = listOf(DownloadProblem.Redirect, DownloadProblem.Unavailable, DownloadProblem.Challenge, DownloadProblem.WrongContent)
            for (problem in errors) {
                val attempted = runCatching { downloader.download(file, save = { _, _, _ -> error("Destination opened") }) }
                assertEquals(problem, (attempted.exceptionOrNull() as DownloadException).problem)
            }
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun doesNotPublishZipAfterConnectionClosesMidBody() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(zipResponseBuilder().onResponseBody(SocketEffect.CloseSocket()).build())
            var started = false
            var published = false
            val attempt = runCatching {
                downloader(server).download(file(server)) { _, _, write ->
                    started = true
                    write(OutputStream.nullOutputStream())
                    published = true
                }
            }
            assertTrue(started)
            assertFalse(published)
            assertEquals(DownloadProblem.Interrupted, (attempt.exceptionOrNull() as DownloadException).problem)
        }
    }

    @Test
    fun cancellationClosesReadAndNeverCompletesDestination() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(zipResponseBuilder().throttleBody(2048, 1, TimeUnit.SECONDS).build())
            val opening = CompletableDeferred<Unit>()
            var published = false
            val job = launch {
                downloader(server).download(file(server)) { _, _, write ->
                    opening.complete(Unit)
                    write(OutputStream.nullOutputStream())
                    published = true
                }
            }
            withTimeout(3_000) {
                opening.await()
                job.cancelAndJoin()
            }
            assertFalse(published)
        }
    }

    @Test
    fun retriesOriginalLinkAfterPartialDownloadIsCancelled() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "/signed-first").build())
            server.enqueue(zipResponseBuilder().throttleBody(2048, 1, TimeUnit.SECONDS).build())
            server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "/signed-second").build())
            server.enqueue(zipResponse())
            val downloader = downloader(server)
            val file = file(server)
            val partial = CompletableDeferred<TransferProgress>()
            val job = launch {
                downloader.download(file, progress = { value ->
                    if (value.bytes in 1 until zip.size.toLong()) partial.complete(value)
                }) { _, _, write -> write(OutputStream.nullOutputStream()) }
            }
            withTimeout(3_000) {
                assertEquals(zip.size.toLong(), partial.await().total)
                job.cancelAndJoin()
            }

            val progress = mutableListOf<TransferProgress>()
            val completed = downloader.download(file, { progress += it }) { _, _, write ->
                ByteArrayOutputStream().apply(write).toByteArray()
            }
            assertArrayEquals(zip, completed)
            assertTrue(progress.zipWithNext().all { (before, after) -> before.bytes <= after.bytes })
            assertEquals(TransferProgress(zip.size.toLong(), zip.size.toLong()), progress.last())
            assertEquals(listOf("/file", "/signed-first", "/file", "/signed-second"),
                (1..4).map { server.takeRequest().url.encodedPath })
        }
    }

    @Test
    fun rejectsPlainTextMasqueradingAsZipBeforeCreatingDestination() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("File temporarily unavailable").addHeader("Content-Type", "application/zip").build())
            val exception = runCatching {
                downloader(server).download(file(server), save = { _, _, _ -> error("Destination opened") })
            }.exceptionOrNull()
            assertEquals(DownloadProblem.WrongContent, (exception as DownloadException).problem)
        }
    }

    private fun downloader(server: MockWebServer) = AttachmentDownloader(allowOrigin = { it.port == server.port })
    private fun file(server: MockWebServer) = Attachment(server.url("/file"), "test.zip")
    private fun zipResponse() = zipResponseBuilder().build()

    private fun zipResponseBuilder() = MockResponse.Builder()
        .body(Buffer().write(zip)).addHeader("Content-Type", "application/zip")

    private val zip: ByteArray = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use { zip ->
            zip.putNextEntry(ZipEntry("test.dat").apply { method = ZipEntry.DEFLATED })
            val random = kotlin.random.Random(123)
            zip.write(random.nextBytes(96 * 1024))
            zip.closeEntry()
        }
    }.toByteArray()
}

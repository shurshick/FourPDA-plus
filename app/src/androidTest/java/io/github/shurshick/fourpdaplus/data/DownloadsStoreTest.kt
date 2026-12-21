package io.github.shurshick.fourpdaplus.data

import android.content.ContentResolver
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

class DownloadsStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver

    @Test
    fun publishesOnlyCompletedFilesInDownloads() {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        if (Build.VERSION.SDK_INT < 29) return
        val name = "fourpda-test-${UUID.randomUUID()}.zip"
        val store = DownloadsStore(resolver)
        val bytes = byteArrayOf(80, 75, 3, 4, 9)
        val saved = store.save(name, "application/zip", null) { it.write(bytes) }
        val file = saved.uri
        assertEquals(name, saved.name)
        assertEquals(bytes.size.toLong(), saved.bytes)
        try {
            assertArrayEquals(bytes, resolver.openInputStream(file)?.use { it.readBytes() })
            assertEquals(1, count(name))
        } finally {
            resolver.delete(file, null, null)
        }
        try {
            store.save(name, "application/zip", null) {
                it.write(bytes)
                throw IOException("connection closed")
            }
            error("Expected transfer to fail")
        } catch (_: IOException) {
            assertEquals(0, count(name))
        }
    }

    @Test
    fun cancellationBeforePublicationRollsBackWithoutReplacingExistingDownload() {
        if (Build.VERSION.SDK_INT < 29) return
        val name = "fourpda-repeat-${UUID.randomUUID()}.zip"
        val store = DownloadsStore(resolver)
        val original = store.save(name, "application/zip", null) { it.write(1) }
        try {
            val result = runCatching {
                store.save(name, "application/zip", null, beforePublish = {
                    throw kotlinx.coroutines.CancellationException()
                }) { it.write(2) }
            }
            check(result.exceptionOrNull() is kotlinx.coroutines.CancellationException)
            assertEquals(1, count(name.substringBeforeLast(".zip"), prefix = true))
            val retry = store.save(name, "application/zip", null) { it.write(3) }
            try {
                assertEquals(1, resolver.openInputStream(original.uri)?.use { it.read() })
                assertEquals(3, resolver.openInputStream(retry.uri)?.use { it.read() })
                check(retry.name != original.name)
                assertEquals(1, count(original.name))
                assertEquals(1, count(retry.name))
            } finally {
                resolver.delete(retry.uri, null, null)
            }
        } finally {
            resolver.delete(original.uri, null, null)
        }
    }

    @Test
    fun downloadsPublicPhotoFromPocoTopic(): Unit = runBlocking {
        val options = InstrumentationRegistry.getArguments()
        assumeTrue(options.getString("live4pda") == "true" && Build.VERSION.SDK_INT >= 29)
        val network = siteConnection()
        val index = SiteHttp(pageClient(network)).get(attachmentIndex("1116225")) as FetchResult.Ok
        val files = requireNotNull(parseAttachments(index.page))
        val photo = files.firstOrNull { it.name.contains("132039") || it.url.pathSegments.last().contains("132039") }
            ?: error("Reference JPEG missing from ${files.size} visible attachments")
        val trace = NetworkTrace()
        val name = "fourpda-test-${UUID.randomUUID()}.jpg"
        val uri = try {
            AttachmentDownloader(network).download(photo, trace = trace) { _, mime, write ->
                DownloadsStore(resolver).save(name, mime, null, write = write)
            }
        } catch (e: DownloadException) {
            throw AssertionError("${e.problem} ${e.status} · ${trace.lines().joinToString(" | ")}", e)
        }
        try {
            val bytes = requireNotNull(resolver.openInputStream(uri.uri)).use { it.readBytes() }
            assertEquals(161_319, bytes.size)
            assertArrayEquals(byteArrayOf(-1, -40, -1), bytes.take(3).toByteArray())
            val checksum = java.security.MessageDigest.getInstance("SHA-256")
                .digest(bytes).joinToString("") { "%02x".format(it) }
            assertEquals("77f8efef5228743c7f2f621108b55c7873898e97c73ec6c0875597ead9df513f", checksum)
            android.util.Log.i("FourPdaTest", "Public photo ${photo.name}: ${bytes.size} bytes, SHA-256 $checksum\n${trace.lines().joinToString("\n")}")
        } finally {
            resolver.delete(uri.uri, null, null)
        }
    }

    @androidx.annotation.RequiresApi(29)
    private fun count(name: String, prefix: Boolean = false): Int {
        val args = Bundle().apply {
            val match = if (prefix) "LIKE" else "="
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.DISPLAY_NAME} $match ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(if (prefix) "$name%" else name))
            if (Build.VERSION.SDK_INT >= 30) putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        return resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID), args, null)
            ?.use { it.count } ?: error("Downloads query failed")
    }
}

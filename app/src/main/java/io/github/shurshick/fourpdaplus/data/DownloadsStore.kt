package io.github.shurshick.fourpdaplus.data

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import java.io.IOException
import java.io.OutputStream

internal data class SavedDownload(val uri: Uri, val name: String, val bytes: Long)

internal class DownloadsStore(private val resolver: ContentResolver) {
    fun save(
        name: String,
        mime: String,
        directory: Uri?,
        beforePublish: () -> Unit = {},
        write: (OutputStream) -> Unit,
    ): SavedDownload {
        val target = storage {
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                })
            } else {
                val tree = requireNotNull(directory)
                val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                DocumentsContract.createDocument(resolver, folder, mime, name)
            }
        } ?: throw DownloadException(DownloadProblem.Storage)

        var saved = false
        try {
            val stream = storage { resolver.openOutputStream(target, "w") }
                ?: throw DownloadException(DownloadProblem.Storage)
            val output = DownloadOutput(stream)
            output.use(write)
            beforePublish()
            if (Build.VERSION.SDK_INT >= 29) {
                val updated = storage {
                    resolver.update(target, ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }, null, null)
                }
                if (updated != 1) throw DownloadException(DownloadProblem.Storage)
            }
            saved = true
            return SavedDownload(target, actualName(target, name), output.bytes)
        } finally {
            if (!saved) {
                val removed = try {
                    if (Build.VERSION.SDK_INT >= 29) resolver.delete(target, null, null) > 0
                    else DocumentsContract.deleteDocument(resolver, target)
                } catch (_: Exception) {
                    false
                }
                if (!removed) Log.w("FourPda", "Could not remove an incomplete download")
            }
        }
    }

    private fun actualName(uri: Uri, fallback: String): String = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: fallback
    } catch (_: RuntimeException) {
        fallback
    }
}

private class DownloadOutput(private val stream: OutputStream) : OutputStream() {
    var bytes: Long = 0
        private set

    override fun write(value: Int) {
        storage { stream.write(value) }
        bytes++
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        storage { stream.write(buffer, offset, length) }
        bytes += length
    }

    override fun flush() = storage { stream.flush() }
    override fun close() = storage { stream.close() }
}

private inline fun <T> storage(operation: () -> T): T = try {
    operation()
} catch (_: IOException) {
    throw DownloadException(DownloadProblem.Storage)
} catch (_: SecurityException) {
    throw DownloadException(DownloadProblem.Storage)
} catch (_: IllegalArgumentException) {
    throw DownloadException(DownloadProblem.Storage)
} catch (_: IllegalStateException) {
    throw DownloadException(DownloadProblem.Storage)
}

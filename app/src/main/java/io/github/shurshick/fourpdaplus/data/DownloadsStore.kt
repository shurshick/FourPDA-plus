package io.github.shurshick.fourpdaplus.data

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.IOException
import java.io.OutputStream

internal class DownloadsStore(private val resolver: ContentResolver) {
    fun save(name: String, mime: String, directory: Uri?, write: (OutputStream) -> Unit): Uri {
        val target = try {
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
        } catch (_: Exception) {
            throw DownloadException(DownloadProblem.Storage)
        } ?: throw DownloadException(DownloadProblem.Storage)

        var saved = false
        try {
            val stream = try {
                resolver.openOutputStream(target, "w")
            } catch (_: IOException) {
                null
            } ?: throw DownloadException(DownloadProblem.Storage)
            stream.use { write(it) }
            if (Build.VERSION.SDK_INT >= 29) {
                val updated = resolver.update(target, ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }, null, null)
                if (updated != 1) throw DownloadException(DownloadProblem.Storage)
            }
            saved = true
            return target
        } catch (_: SecurityException) {
            throw DownloadException(DownloadProblem.Storage)
        } finally {
            if (!saved) {
                val removed = try {
                    if (Build.VERSION.SDK_INT >= 29) resolver.delete(target, null, null) > 0
                    else DocumentsContract.deleteDocument(resolver, target)
                } catch (_: Exception) {
                    false
                }
                if (!removed) android.util.Log.w("FourPda", "Could not remove an incomplete download")
            }
        }
    }
}

package io.github.shurshick.fourpdaplus.data

import android.content.Context
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.toByteString

internal val ClientRelease.hasChecksum get() = sha256 != null && size in 1..268435456L

internal suspend fun ClientRelease.fetchApk(context: Context, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
    if (!hasChecksum || url != "$REPOSITORY_URL/releases/download/v$name/FourPDA-plus-$name.apk") throw IOException()
    val folder = File(context.cacheDir, "updates").apply { mkdirs() }
    val file = File.createTempFile("update-", ".apk", folder)
    val client = OkHttpClient.Builder().followSslRedirects(false).callTimeout(5, TimeUnit.MINUTES).build()
    val call = client.newCall(Request.Builder().url(url).build())
    val cancel = launch(start = CoroutineStart.UNDISPATCHED) {
        try { awaitCancellation() } finally { call.cancel() }
    }
    try {
        val digest = MessageDigest.getInstance("SHA-256")
        call.execute().use { response ->
            if (response.code != 200) throw IOException()
            val input = response.body.byteStream()
            val buffer = ByteArray(65536)
            var copied = 0L
            file.outputStream().use { output ->
                while (true) {
                    ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    copied += count
                    if (copied > size) throw IOException()
                    output.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                    progress((100 * copied / size).toInt())
                }
            }
            if (copied != size || digest.digest().toByteString().hex() != sha256) throw IOException()
        }
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val info = pm.getPackageArchiveInfo(file.absolutePath, 0)
        if (info == null || info.packageName != context.packageName || info.versionName != name) throw IOException()
        folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000 }?.forEach { it.delete() }
        file
    } catch (e: Exception) {
        file.delete()
        throw e
    } finally { cancel.cancel() }
}

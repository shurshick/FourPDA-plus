package io.github.shurshick.fourpdaplus.data

import android.content.ContentResolver
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import androidx.core.net.toUri
import androidx.test.platform.app.InstrumentationRegistry
import io.github.shurshick.fourpdaplus.FourPdaApp
import io.github.shurshick.fourpdaplus.MainActivity
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

class MiHomeDownloadLiveTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as FourPdaApp
    private val archive = "MiHome_11.0.622_11000622_vevs.zip"

    @Test fun cancelsAndRetriesRealMiHomeZipInAndroidDownloads(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("download4pda") == "true")
        if (Build.VERSION.SDK_INT < 30) return@runBlocking
        val network = requireDirectWifi()
        app.auth.restore()
        requireNotNull(app.auth.account.value) { "A signed-in 4PDA session is required" }
        val before = files()
        val start = SystemClock.elapsedRealtime()
        app.startActivity(Intent(Intent.ACTION_VIEW,
            (Site.HOME + "forum/dl/post/36355436/$archive").toUri(), app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        await(archive)
        click("Скачать")
        val progress = awaitMatching("ZIP download progress", 180) {
            val text = it.text?.toString().orEmpty()
            Regex("""^[1-9][0-9]*% · .+ из .+$""").matches(text) || text == "Повторить"
        }
        check(progress.text.toString() != "Повторить") { "The first request failed: ${traceOrStatus()}" }
        val pending = (files() - before.toSet()).single()
        check(pending.pending) { "The unfinished ZIP is already visible in Downloads" }
        click("Отменить")
        await("Скачивание отменено")
        check(files() == before) { "Downloads changed after cancellation" }
        Log.i("MiHomeLive", "Cancelled on Wi-Fi without VPN at ${progress.text}. Pending entry removed.")

        check(requireDirectWifi() == network) { "Android network changed before retry" }
        val retryStarted = SystemClock.elapsedRealtime()
        click("Повторить")
        await("Отменить")
        if (InstrumentationRegistry.getArguments().getString("background4pda") == "true") {
            instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            click("В фоне")
            await("Фоновая загрузка")
            instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
            kotlinx.coroutines.delay(2000)
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            click("Фоновая загрузка")
        }
        val terminal = awaitMatching("completed ZIP download", 640) {
            it.text?.toString() in setOf("Сохранено в папке «Загрузки»", "Повторить")
        }
        check(terminal.text.toString() != "Повторить") { "Retry failed: ${traceOrStatus()}" }
        val elapsed = SystemClock.elapsedRealtime() - retryStarted
        check(requireDirectWifi() == network) { "Android network changed during the run" }
        val complete = (files() - before.toSet()).single()
        check(!complete.pending && complete.path == "Download/")
        assertEquals(184_614_588L, complete.bytes)
        val digest = requireNotNull(app.contentResolver.openInputStream(complete.uri)).use { stream ->
            val sha = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                sha.update(buffer, 0, count)
            }
            sha.digest().toHexString()
        }
        assertEquals("d2a4ff7accfea36da46a49f2af82fc6ddc6e6adf15f8de66d6cf6f8eeb751ddc", digest)
        val entries = requireNotNull(app.contentResolver.openInputStream(complete.uri)).use { stream ->
            ZipInputStream(stream).use { zip ->
                val buffer = ByteArray(128 * 1024)
                var count = 0
                while (zip.nextEntry != null) {
                    // Reading each entry to EOF makes ZipInputStream verify its CRC.
                    while (zip.read(buffer) >= 0) { /* drain */ }
                    count++
                }
                count
            }
        }
        check(entries > 0)
        Log.i("MiHomeLive", "Saved ${complete.name}, ${complete.bytes} bytes in ${complete.path}, " +
            "retry ${elapsed} ms, test ${SystemClock.elapsedRealtime() - start} ms, CRC $entries entries, SHA-256 $digest")
        Log.i("MiHomeLive", traceOrStatus())
    }

    private data class DownloadRow(val uri: Uri, val name: String, val path: String, val bytes: Long, val pending: Boolean)

    @RequiresApi(30)
    private fun files(): List<DownloadRow> {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.IS_PENDING)
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(archive.substringBeforeLast('.') + "%"))
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        return requireNotNull(app.contentResolver.query(collection, columns, args, null)).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(DownloadRow(Uri.withAppendedPath(collection, cursor.getLong(0).toString()), cursor.getString(1),
                        cursor.getString(2), cursor.getLong(3), cursor.getInt(4) != 0))
                }
            }.sortedBy { it.uri.toString() }
        }
    }

    private fun requireDirectWifi(): android.net.Network {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val active = requireNotNull(manager.activeNetwork)
        val capabilities = requireNotNull(manager.getNetworkCapabilities(active))
        check(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) { "Live test requires Wi-Fi without Android VPN" }
        return active
    }

    private fun traceOrStatus(): String = runCatching { readTrace() }.getOrElse {
        instrumentation.uiAutomation.rootInActiveWindow?.let(::visibleTexts).orEmpty().joinToString(" | ")
    }

    private fun readTrace(): String {
        click("Сетевой отчёт")
        val node = awaitMatching("download trace", 30) { it.text?.toString()?.contains("Запрос · ") == true }
        return node.text.toString().also { click("Закрыть") }
    }

    private fun click(label: String) {
        repeat(5) {
            var node: AccessibilityNodeInfo? = await(label)
            while (node != null && !node.isClickable) node = node.parent
            if (node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return
            SystemClock.sleep(250)
        }
        error("Cannot press $label")
    }

    private fun await(label: String, attempts: Int = 60): AccessibilityNodeInfo =
        awaitMatching(label, attempts) { it.text?.toString() == label || it.contentDescription?.toString() == label }

    private fun awaitMatching(
        label: String, attempts: Int, predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (predicate(node)) return node
            return (0 until node.childCount).firstNotNullOfOrNull { node.getChild(it)?.let(::find) }
        }
        repeat(attempts) {
            val match = instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
            if (match != null) return match
            SystemClock.sleep(250)
        }
        val fields = instrumentation.uiAutomation.rootInActiveWindow?.let(::visibleTexts).orEmpty()
        error("Missing $label. Visible status: ${fields.joinToString(" | ")}")
    }

    private fun visibleTexts(node: AccessibilityNodeInfo): List<String> =
        listOfNotNull(node.text?.toString()?.takeIf { it.isNotBlank() }) +
            (0 until node.childCount).flatMap { node.getChild(it)?.let(::visibleTexts).orEmpty() }
}

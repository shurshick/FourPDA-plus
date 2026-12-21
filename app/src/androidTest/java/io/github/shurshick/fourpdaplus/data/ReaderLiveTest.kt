package io.github.shurshick.fourpdaplus.data

import android.content.ContentValues
import android.content.Intent
import android.graphics.Rect
import android.view.KeyEvent
import android.view.MotionEvent

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.provider.MediaStore
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.net.toUri
import androidx.test.platform.app.InstrumentationRegistry
import io.github.shurshick.fourpdaplus.FourPdaApp
import io.github.shurshick.fourpdaplus.MainActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.jsoup.Jsoup

class ReaderLiveTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrument.targetContext.applicationContext as FourPdaApp

    @Test fun opensTopicMenusPagesAndQuoteForm(): Unit = runBlocking {
        requireLive()
        app.auth.restore()
        requireNotNull(app.auth.account.value) { "This check needs a signed-in 4PDA session" }
        open(PageKey(PageKind.Topic, Site.HOME + "forum/index.php?showtopic=1116225"))
        await("Ответить")
        await("Вложения")
        click("Меню темы")
        await("Избранное")
        await("Заметки темы")
        await("Поиск по теме")
        back()
        click("Следующая страница")
        await("Вложения")
        clickMatching("second page") { it.text?.toString()?.matches(Regex("2 из [0-9]+|Страница 2")) == true }
        await("Перейти на страницу")
        click("Отмена")
        back()
        await("Вложения")
        tapWebAction("Действия с сообщением")
        await("Ссылка на сообщение")
        await("Заметка")
        click("Цитата")
        await("Ответ в теме")
        awaitMatching("filled quote") { isEditor(it) && it.text.toString().contains("[quote") }
        back()
    }

    @Test fun preparesForumReplyAndReopensDraftWithoutPublishing(): Unit = runBlocking {
        requireLive()
        assumeTrue(android.os.Build.VERSION.SDK_INT >= 29)
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        val (key, draftKey) = chooseDraftTestTopic(account)

        val fileName = "FourPDA-editor-check-${SystemClock.elapsedRealtime()}.txt"
        val resolver = app.contentResolver
        val file = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
        }))
        requireNotNull(resolver.openOutputStream(file)).use { it.write("Local editor check".toByteArray()) }

        try {
            open(key)
            click("Ответить")
            val editor = awaitMatching("message editor", ::isEditor)
            check(editor.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            awaitMatching("focused editor") { isEditor(it) && it.isFocused }
            instrument.sendStringSync("Local draft ")
            click("Жирный")
            instrument.sendStringSync("Bold")
            val expectedBody = "Local draft [b]Bold[/b]"
            withTimeout(8_000) {
                while (app.drafts.get(account.id, draftKey)?.body != expectedBody) delay(150)
            }
            click("Предпросмотр")
            await("Редактор")
            awaitMatching("rendered preview") { it.text?.toString()?.contains("Bold") == true && it.className != "android.widget.EditText" }
            click("Редактор")
            attachDocument(fileName)
            await(fileName)
            click("Меню редактора")
            click("Сохранить черновик")
            await("Ответить")
            val saved = requireNotNull(app.drafts.get(account.id, draftKey))
            check(saved.body == expectedBody)
            check(saved.attachmentUri != null)
            click("Ответить")
            await(fileName)
            click("Предпросмотр")
            awaitMatching("restored preview") { it.text?.toString()?.contains("Bold") == true && it.className != "android.widget.EditText" }
            click("Редактор")
            click("Убрать файл")
            click("Меню редактора")
            click("Сохранить черновик")
            await("Ответить")
            val updated = requireNotNull(app.drafts.get(account.id, draftKey))
            check(updated.body == saved.body && updated.attachmentUri == null)
        } finally {
            app.drafts.remove(account.id, draftKey)
            resolver.delete(file, null, null)
        }
    }

    private suspend fun chooseDraftTestTopic(account: ForumAccount): Pair<PageKey, String> {
        val http = SiteHttp(pageClient(account.http))
        val preferred = InstrumentationRegistry.getArguments().getString("editorTopicId")
        val favorites = (http.get(favoritesUrl.toString()) as? FetchResult.Ok)?.let { parseFavorites(it.page) }
        val candidates = (listOfNotNull(preferred) + favorites?.items.orEmpty().mapNotNull { topicId(it.entry.key.url) })
            .filter { it.toLongOrNull()?.let { id -> id > 0 } == true }.distinct().take(8)
        val repository = app.forumPages(account)
        for (topic in candidates) {
            val key = PageKey(PageKind.Topic, forumHome.newBuilder().addQueryParameter("showtopic", topic).build().toString())
            val page = (repository.refresh(key) as? RefreshResult.Content)?.value as? Page.Reader ?: continue
            val forum = page.forum?.let { Site.link(key.url, it.url) }?.queryParameter("showforum") ?: continue
            val target = ComposerTarget(PostMode.Reply, forum, topic, null)
            if (app.drafts.get(account.id, target.draftKey) != null) continue
            val form = try { PostComposer(http).load(target) } catch (_: FavoritesFailure) { continue }
            if (form.fileField != null) return key to target.draftKey
        }
        error("No open forum topic with an attachment form and an unused local draft")
    }

    private fun attachDocument(fileName: String) {
        click("Прикрепить файл")
        val file = findMatching(8) { it.matches(fileName) }
        if (file == null) {
            clickMatching("document locations") {
                it.contentDescription?.toString() in setOf("Show roots", "Show locations", "Показать источники",
                    "Показать корневые папки", "Открыть панель навигации", "Open navigation drawer")
            }
            clickMatching("Downloads folder") { it.matches("Downloads") || it.matches("Загрузки") }
        }
        click(fileName)
    }

    @Test fun opensExistingQmsChecksDraftRefreshSearchAndProfileWithoutSending(): Unit = runBlocking {
        requireLive()
        val member = requireNotNull(InstrumentationRegistry.getArguments().getString("qmsMember"))
        val subject = requireNotNull(InstrumentationRegistry.getArguments().getString("qmsSubject"))
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        val repo = app.forumPages(account)
        val dialogs = (repo.refresh(qmsPage(member)) as RefreshResult.Content).value as Page.Listing
        val key = dialogs.entries.single { it.title == subject }.key
        val before = (repo.refresh(key) as RefreshResult.Content).value as Page.QmsChat
        check(before.canReply && before.messages.isNotEmpty())
        open(key)
        await("Обновить диалог")
        await("Отправить")
        val field = awaitMatching("QMS editor", ::isEditor)
        check(!await("Отправить").isEnabled)
        check(field.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        awaitMatching("focused QMS editor") { isEditor(it) && it.isFocused }
        instrument.sendStringSync("Local draft")
        awaitMatching("QMS draft") { isEditor(it) && it.text?.toString() == "Local draft" }
        awaitMatching("send available") { it.matches("Отправить") && it.isEnabled }
        click("Обновить диалог")
        awaitMatching("refresh completed") { it.matches("Обновить диалог") && it.isEnabled }
        val draft = awaitMatching("draft after refresh") { isEditor(it) && it.text?.toString() == "Local draft" }
        check(draft.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrument.sendKeyDownUpSync(KeyEvent.KEYCODE_MOVE_END)
        repeat("Local draft".length) { instrument.sendKeyDownUpSync(KeyEvent.KEYCODE_DEL) }
        awaitMatching("send unavailable") { it.matches("Отправить") && !it.isEnabled }
        click("Меню диалога")
        await("Профиль собеседника")
        click("Найти на странице")
        await("Закрыть поиск")
        click("Закрыть поиск")
        click("Меню диалога")
        click("К последним сообщениям")
        click("Меню диалога")
        click("Профиль собеседника")
        await("Написать в QMS")
        val after = (repo.refresh(key) as RefreshResult.Content).value as Page.QmsChat
        check(after.messages == before.messages) { "The test dialog changed during the read-only check" }
    }


    @Test fun savesLiveTopicPageThroughAndroidFilePicker(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("readerExport4pda") == "true")
        app.auth.restore()
        requireNotNull(app.auth.account.value)
        open(PageKey(PageKind.Topic, Site.HOME + "forum/index.php?showtopic=1116225"))
        await("Ответить")
        click("Следующая страница")
        awaitMatching("second topic page") { it.text?.toString()?.matches(Regex("2 из [0-9]+|Страница 2")) == true }

        click("Меню темы")
        click("Сохранить страницу")
        awaitMatching("Android document picker") { it.packageName?.toString()?.endsWith("documentsui") == true }
        back()

        click("Меню темы")
        click("Сохранить страницу")
        chooseDownloads()
        val field = awaitMatching("export file name") {
            it.packageName?.toString()?.endsWith("documentsui") == true &&
                it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
        }
        check(field.text?.toString()?.endsWith("стр. 2.html") == true) { "Wrong page file name: ${field.text}" }
        val fileName = "FourPDA-topic-export-${SystemClock.elapsedRealtime()}.html"
        val path = "/sdcard/Download/$fileName"
        val title = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, fileName)
        }
        check(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, title))
        try {
            clickMatching("save HTML") {
                it.text?.toString()?.let { label -> label.equals("Save", true) || label.equals("Сохранить", true) } == true
            }
            await("Меню темы")
            val data = withTimeout(8_000) {
                var exported: String
                do {
                    exported = shellOutput("cat $path")
                    if (!exported.trimEnd().endsWith("</html>")) delay(300)
                } while (!exported.trimEnd().endsWith("</html>"))
                exported
            }
            val document = Jsoup.parse(data)
            check(document.title().contains("POCO F8 Ultra", ignoreCase = true))
            check(document.select("section[id^=entry]").size > 1)
            check(document.selectFirst("nav a")?.attr("href")?.contains("showtopic=1116225&st=") == true)
            check(document.select("img, script, .post-menu").isEmpty())
            Log.i("ReaderLive", "Saved live topic page 2 via Android Downloads: ${document.select("section[id^=entry]").size} posts, ${data.toByteArray().size} bytes")

            repeat(5) { if (findMatching(3) { it.matches("Настройки") && it.isVisibleToUser } == null) back() }
            click("Настройки")
            click("Сохранённые страницы")
            click("Открыть HTML")
            if (findMatching(6) { it.matches(fileName) && it.isVisibleToUser } == null) chooseDownloads()
            click(fileName)
            awaitMatching("offline topic title") { it.isVisibleToUser && it.text?.toString() == document.title() }
            await("Открыть на 4PDA")
            Log.i("ReaderLive", "Opened the exported HTML in the offline reader")
        } finally {
            shellOutput("rm -f $path")
        }
    }

    private fun chooseDownloads() {
        clickMatching("document locations") {
            it.contentDescription?.toString() in setOf("Show roots", "Show locations", "Показать источники",
                "Показать корневые папки", "Открыть панель навигации", "Open navigation drawer")
        }
        clickMatching("Downloads location") {
            it.isVisibleToUser && it.viewIdResourceName == "android:id/title" &&
                (it.matches("Downloads") || it.matches("Загрузки"))
        }
    }

    private fun shellOutput(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrument.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    private fun requireLive() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("reader4pda") == "true")
    }

    private fun open(key: PageKey) {
        app.startActivity(Intent(Intent.ACTION_VIEW, key.url.toUri(), app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }

    private fun back() {
        instrument.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        SystemClock.sleep(300)
    }

    private fun tapWebAction(label: String) {
        val node = awaitMatching(label) { it.matches(label) && it.isVisibleToUser }
        val bounds = Rect().also(node::getBoundsInScreen)
        check(!bounds.isEmpty) { "The web action is outside the viewport" }
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action,
                bounds.exactCenterX(), bounds.exactCenterY(), 0)
            try { check(instrument.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
        }
    }

    private fun click(label: String) = clickMatching(label) { it.matches(label) }

    private fun clickMatching(label: String, predicate: (AccessibilityNodeInfo) -> Boolean) {
        var node: AccessibilityNodeInfo? = awaitMatching(label, predicate)
        while (node != null && !node.isClickable) node = node.parent
        check(node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { "Unable to open $label" }
    }

    private fun isEditor(node: AccessibilityNodeInfo): Boolean =
        node.packageName?.toString() == app.packageName &&
            node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }

    private fun await(label: String) = awaitMatching(label) { it.matches(label) }

    private fun AccessibilityNodeInfo.matches(label: String): Boolean =
        text?.toString() == label || contentDescription?.toString() == label

    private fun awaitMatching(label: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo =
        findMatching(42, predicate) ?: error("Missing $label")

    private fun findMatching(attempts: Int, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (predicate(node)) return node
            return (0 until node.childCount).firstNotNullOfOrNull { i -> node.getChild(i)?.let(::find) }
        }
        repeat(attempts) {
            val root = instrument.uiAutomation.rootInActiveWindow
            val match = root?.let(::find)
            if (match != null) return match
            SystemClock.sleep(275)
        }
        return null
    }
}

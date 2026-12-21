package io.github.shurshick.fourpdaplus.data

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.view.MotionEvent

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.provider.MediaStore
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.net.toUri
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import io.github.shurshick.fourpdaplus.FourPdaApp
import io.github.shurshick.fourpdaplus.MainActivity
import io.github.shurshick.fourpdaplus.preferences
import io.github.shurshick.fourpdaplus.ui.ThemeChoice
import io.github.shurshick.fourpdaplus.ui.themeChoice
import io.github.shurshick.fourpdaplus.ui.writeTheme
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.jsoup.Jsoup

class ReaderLiveTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrument.targetContext.applicationContext as FourPdaApp

    @Test fun opensAuthorProfilesFromLiveTopic(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("postAuthor4pda") == "true")
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        val url = forumHome.newBuilder().addQueryParameter("showtopic", "1116225")
            .addQueryParameter("st", "20").build().toString()
        val response = (SiteHttp(pageClient(account.http)).get(url) as FetchResult.Ok).page
        val realHeader = requireNotNull(Jsoup.parse(response.html, response.url).selectFirst(".post_header:has(.post_nick)"))
        val nick = requireNotNull(realHeader.selectFirst(".post_nick")).postAuthorName()
        val sourceReputation = requireNotNull(realHeader.selectFirst("a[href*=act=rep][href*=view=history]"))
        val reputation = sourceReputation.text()
        val member = requireNotNull(Site.link(response.url, sourceReputation.attr("href"))?.queryParameter("mid"))
        val reputationLabel = "Реп. $reputation · История репутации · $nick"
        val avatarLabel = "Аватар $nick"
        val post = requireNotNull(realHeader.closest("[data-post]")).attr("data-post")
        check(post.isNotEmpty() && post.all(Char::isDigit))

        open(PageKey(PageKind.Topic, url))
        await(reputationLabel)
        await(avatarLabel)
        val image = "document.querySelector('#entry$post .post-avatar img')"
        val width = withTimeout(12_000) {
            var naturalWidth = 0
            while (naturalWidth == 0) {
                naturalWidth = evaluateTopic("$image?.naturalWidth || 0").toInt()
                if (naturalWidth == 0) delay(250)
            }
            naturalWidth
        }
        Log.i("PostAuthor", "WebView decoded the profile image at $width px")
        delay(250)
        val screenshot = instrument.uiAutomation.takeScreenshot()
        try {
            File(app.cacheDir, "post-author-header.png").outputStream().use { output ->
                check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, output))
            }
        } finally {
            screenshot.recycle()
        }

        tapWebAction(avatarLabel)
        await("Действия с профилем")
        await(nick)
        back()
        tapWebAction(nick)
        await("Действия с профилем")
        await(nick)
        Log.i("PostAuthor", "The real avatar and nick opened the same profile. Reputation: $reputation")

        val expected = (app.forumPages(account).refresh(reputationPage(member)) as RefreshResult.Content).value as Page.Reputation
        val first = expected.items.first()
        back()
        tapWebAction(reputationLabel)
        await("Получена")
        await(expected.title)
        await(first.user?.title ?: first.date)
        back()
        await(reputationLabel)
        Log.i("PostAuthor", "Opened ${expected.items.size} live reputation events for member $member and returned to the post")
    }

    private suspend fun evaluateTopic(script: String): String = suspendCancellableCoroutine { pending ->
        fun find(view: View): WebView? = when (view) {
            is WebView -> view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
            else -> null
        }
        instrument.runOnMainSync {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).single()
            val web = requireNotNull(find(activity.window.decorView))
            web.evaluateJavascript(script) { pending.resume(it) }
        }
    }

    @Test fun resumesSavedPostFromLiveForumHistory(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("topicPosition4pda") == "true")
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        val topic = "1116225"
        val url = forumHome.newBuilder().addQueryParameter("showtopic", topic).addQueryParameter("st", "20").build()
        val before = app.history.get(account.id, topic)
        try {
            open(PageKey(PageKind.Topic, url.toString()))
            await("#21")
            val target = evaluateTopic("""
                (() => {
                    const posts = [...document.querySelectorAll('section.forum-post')];
                    const item = posts.slice(4, -3).find(post => post.offsetHeight > 160) || posts[6];
                    item.scrollIntoView();
                    return item.id.slice(5);
                })()
            """.trimIndent()).removeSurrounding("\"")
            check(target.isNotEmpty() && target.all(Char::isDigit))
            val savedUrl = url.newBuilder().fragment("entry$target").build().toString()
            val saved = withTimeout(12_000) {
                var visited = app.history.get(account.id, topic)
                while (visited?.url != savedUrl) {
                    delay(200)
                    visited = app.history.get(account.id, topic)
                }
                checkNotNull(visited)
            }

            app.startActivity(Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            click("Форум")
            click("История")
            click(saved.title)
            await("Действия с сообщением")
            withTimeout(12_000) {
                while (visibleTopicPost() != target) delay(200)
            }
            Log.i("TopicPosition", "Restored post $target on page 2 from forum history in a fresh activity task")
        } finally {
            if (before == null) app.history.remove(account.id, topic) else app.history.put(before)
        }
    }

    private suspend fun visibleTopicPost(): String = evaluateTopic("""
        [...document.querySelectorAll('section.forum-post')].find(
            node => node.getBoundingClientRect().bottom > 1
        )?.id?.slice(5) || ''
    """.trimIndent()).removeSurrounding("\"")

    @Test fun readsLiveTopicPostPresentation(): Unit = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("topicPresentation4pda") == "true")
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        val target = forumHome.newBuilder().addQueryParameter("showtopic", "1117490")
            .addQueryParameter("view", "findpost").addQueryParameter("p", "146564410").build().toString()
        val key = PageKey(PageKind.Topic, target)
        val repo = app.forumPages(account)
        val response = repo.refresh(key) as RefreshResult.Content
        val original = response.value as Page.Reader
        val enriched = repo.topicSignatures(key, response.url, original)
        val posts = Jsoup.parseBodyFragment(enriched.html).select("section.forum-post")
        check(posts.size > 1 && posts.all { it.children().any { node -> node.hasClass("post-header") } })
        check(posts.any { it.selectFirst(".post-byline small") != null && it.selectFirst(".post-byline span") != null })
        val signatures = posts.count { it.selectFirst("footer.post-signature") != null }
        check(signatures > 0) { "No signatures attached to the mobile posts of a live topic" }
        Log.i("TopicPresentation", "Matched $signatures signatures to ${posts.size} posts in DNS Club")
        val signed = posts.filter { it.selectFirst("footer.post-signature") != null }
            .minBy { it.selectFirst(".post-text")?.text()?.length ?: Int.MAX_VALUE }
        val signedUrl = forumHome.newBuilder().addQueryParameter("showtopic", "1117490")
            .addQueryParameter("view", "findpost").addQueryParameter("p", signed.id().removePrefix("entry")).build()
        open(PageKey(PageKind.Topic, signedUrl.toString()))
        await("Подпись")
        Log.i("TopicPresentation", "Found a signature in the rendered post")

        val topic = PageKey(PageKind.Topic, Site.HOME + "forum/index.php?showtopic=1116225&st=20")
        val previous = app.preferences.themeChoice().first()
        try {
            for ((choice, header) in listOf(
                ThemeChoice.Light to 0xFFE8EFF8.toInt(),
                ThemeChoice.Dark to 0xFF222D3C.toInt(),
                ThemeChoice.Amoled to 0xFF131B28.toInt(),
            )) {
                app.preferences.writeTheme(choice)
                open(topic)
                await("#21")
                await("Действия с сообщением")
                if (args.getString("topicScreenshots") == "true") captureTopicTheme(choice, header)
            }
        } finally {
            app.preferences.writeTheme(previous)
        }
    }

    private suspend fun captureTopicTheme(choice: ThemeChoice, header: Int) {
        withTimeout(10_000) {
            while (true) {
                val bitmap = instrument.uiAutomation.takeScreenshot()
                try {
                    val left = bitmap.width / 5
                    val right = bitmap.width * 4 / 5
                    val visibleHeader = (bitmap.height / 8 until bitmap.height * 4 / 5 step 5).any { y ->
                        (left..right step 35).all { x -> bitmap.getPixel(x, y) == header }
                    }
                    if (visibleHeader) {
                        File(app.cacheDir, "topic-${choice.name.lowercase()}.png").outputStream().use { stream ->
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
                        }
                        Log.i("TopicPresentation", "Rendered ${choice.name} topic headers on device")
                        return@withTimeout
                    }
                } finally {
                    bitmap.recycle()
                }
                delay(300)
            }
        }
    }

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

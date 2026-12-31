package io.github.shurshick.fourpdaplus.data

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import okhttp3.ResponseBody.Companion.toResponseBody
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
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
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import io.github.shurshick.fourpdaplus.preferences
import io.github.shurshick.fourpdaplus.ui.readingSettings
import io.github.shurshick.fourpdaplus.ui.ThemeChoice
import io.github.shurshick.fourpdaplus.ui.FavoriteOpening
import io.github.shurshick.fourpdaplus.ui.favoriteOpening
import io.github.shurshick.fourpdaplus.ui.writeFavoriteOpening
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

    @Test fun opensLiveMentions(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("forms") == "true")
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        val http = SiteHttp(pageClient(account.http))
        val mentions = (http.get(Site.mentions.url) as FetchResult.Ok).page
        val listing = requireNotNull(parseMentions(Jsoup.parse(mentions.html, mentions.url)))
        open(Site.mentions)
        await(listing.entries.firstOrNull()?.title ?: "Упоминаний пока нет")
    }

    @Test fun readsCommunityForms(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("community") == "true")
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        val http = SiteHttp(pageClient(account.http))
        val form = Community(http, account.id) { true }.profile()
        check(form != null && "email" !in form.values && "city" in form.values)
        val article = PageKey(PageKind.Article, Site.HOME + "2026/12/31/464996/")
        val response = http.get(article.url) as FetchResult.Ok
        val content = FourPdaParser(account.id).parse(article, response.page) as Page.Reader
        Log.i("CommunityForms", "Comments ${content.comments}, write ${content.canComment}, replies ${content.replies.size}, like ${content.canLike}, ratings ${content.likeTargets.count { it != "0" }}")
        open(Site.profile(account.id))
        click("Действия с профилем")
        click("Изменить профиль")
        val input = awaitMatching("profile input") { isEditor(it) && it.isEnabled }
        check(input.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        setEditorText("Тест")
        click("Сохранить")
        await("Сохранить на 4PDA?")
        click("Отмена")
        await("Изменить профиль")
        click("Отмена")
        await("Закрыть без сохранения?")
        click("Закрыть")
        check(Community(http, account.id) { true }.profile()?.values == form.values)
        open(article)
        await("Написать комментарий")
        val offline = requireNotNull(app.pages.cached(article)).value as Page.Reader
        check(!offline.canComment && offline.likeTargets.isEmpty() && offline.title == content.title)
        click("Написать комментарий")
        check(awaitMatching("comment input", ::isEditor).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        setEditorText("Только локальная проверка")
        check(app.readingSettings().first().confirmComment) { "Live test requires comment confirmation" }
        click("Опубликовать")
        await("Опубликовать на 4PDA?")
        click("Отмена")
        await("Новый комментарий")
        click("Отмена")
        await("Закрыть без сохранения?")
        click("Закрыть")
        await("Меню страницы")
        if (content.canLike) {
            click("Меню страницы")
            clickMatching("like article") { it.text?.toString()?.startsWith("Нравится · ") == true && it.isVisibleToUser }
            await("Оценить статью?")
            click("Отмена")
        }
        check(content.replies.isNotEmpty() && content.likeTargets.any { it != "0" })
        suspend fun action(parameter: String) {
            check(evaluateTopic("""(() => {
                const a = document.querySelector('.news-comment .news-actions a[href*="$parameter"]')
                if (!a) return false
                a.click()
                return true
            })()""") == "true")
        }
        action("fp_reply")
        awaitMatching("reply dialog") { it.text?.toString()?.startsWith("Ответ для ") == true }
        click("Отмена")
        action("fp_like")
        await("Оценить комментарий?")
        click("Отмена")
    }

    @Test fun editsOwnPostWithoutPublishing(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("forms") == "true")
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        val http = SiteHttp(pageClient(account.http))
        suspend fun get(url: String) = (http.get(url) as FetchResult.Ok).page
        val home = get(forumHome.toString())
        val doc = Jsoup.parse(home.html, home.url)
        val mine = doc.select("a[href*=username-id]").mapNotNull { Site.link(doc.location(), it.attr("href")) }
            .first { it.queryParameter("username-id") == account.id && it.queryParameter("act") == "search" }
        val posts = searchForum(http, mine).entries
        for (entry in posts.take(3)) {
            val post = postTarget(entry.key.url) ?: continue
            val topic = topicId(entry.key.url) ?: continue
            val page = FourPdaParser().parse(entry.key, get(entry.key.url)) as? Page.Reader ?: continue
            val forum = page.forum?.let { Site.link(it.url, it.url)?.queryParameter("showforum") } ?: continue
            if (post !in page.editablePosts) continue
            val target = ComposerTarget(PostMode.Edit, forum, topic, post)
            if (app.drafts.get(account.id, target.draftKey) != null) continue
            val form = PostComposer(http).load(target)
            check(form.text.isNotBlank())
            check(form.hidden.contains("p" to post) && form.hidden.contains("t" to topic))
            val published = PostComposer(http).currentFiles(target)
            Log.i("CommunityForms", "Listed attachments: ${published?.size}")
            val marker = "Local preview only"
            val changed = form.text + "\n[b]" + marker + "[/b]"
            suspend fun edit(expected: String): AccessibilityNodeInfo {
                await("Действия с сообщением")
                check(evaluateTopic("""
                    (() => {
                        const menu = document.querySelector('#entry$post .post-menu')
                        if (!menu) return false
                        menu.click()
                        return true
                    })()
                """.trimIndent()) == "true")
                click("Редактировать")
                await("Правка сообщения")
                return awaitMatching("edit BBCode") { isEditor(it) && it.text?.toString() == expected }
            }
            try {
                open(entry.key)
                val editor = edit(form.text)
                if (!published.isNullOrEmpty()) {
                    click("Меню редактора")
                    click("Файлы сообщения")
                    click("Удалить…")
                    await("Удалить файл с 4PDA?")
                    click("Отмена")
                    click("Закрыть")
                    check(PostComposer(http).currentFiles(target) == published)
                }
                check(editor.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                setEditorText(changed)
                click("Предпросмотр")
                await("Редактор")
                withTimeout(10_000) {
                    while (evaluateTopic("document.body?.innerText.includes('$marker')") != "true") delay(150)
                }
                click("Редактор")
                click("Меню редактора")
                click("Сохранить черновик")
                await("Меню темы")
                check(app.drafts.get(account.id, target.draftKey)?.body == changed)
                edit(changed)
                val request = postBody(form, changed, form.title, form.reason, form.signature == true,
                    form.emoticons == true, app.contentResolver, emptyList()) as okhttp3.FormBody
                fun encoded(field: String) = request.encodedValue((0 until request.size).single { request.name(it) == field })
                check(encoded("p") == post && encoded("t") == topic)
                check(listOf("UTF-8", "windows-1251").any { encoding ->
                    java.net.URLDecoder.decode(encoded(form.textField), encoding) == changed &&
                        (form.reasonField == null || java.net.URLDecoder.decode(encoded(form.reasonField), encoding) == form.reason)
                })
                check(PostComposer(http).load(target).text == form.text)
                return@runBlocking
            } finally {
                if (app.drafts.get(account.id, target.draftKey)?.body == changed) {
                    app.drafts.remove(account.id, target.draftKey)
                }
            }
        }
        error("No editable post without an existing draft")
    }

    @Test fun pullsToRefreshInNewsAndLiveTopic(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("forumControls4pda") == "true")
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        app.startActivity(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        await("Поиск новостей")
        awaitMatching("ready news page") { node ->
            node.actionList.any { it.label?.toString() == "Обновить" }
        }
        instrument.uiAutomation.waitForIdle(400, 8000)
        val newsList = awaitMatching("vertical feed") {
            it.isScrollable && it.isVisibleToUser && it.packageName?.toString() == app.packageName &&
                it.actionList.any { action -> action.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id }
        }
        val newsBefore = requireNotNull(app.pages.cached(Site.allNews)).storedAt
        swipeDown(newsList)
        withTimeout(12_000) {
            while ((app.pages.cached(Site.allNews)?.storedAt ?: 0) <= newsBefore) delay(200)
        }
        Log.i("ForumControls", "Real pull-to-refresh refreshed the news cache")
        val topic = "1116225"
        val previous = app.history.get(account.id, topic)
        try {
            val url = forumHome.newBuilder().addQueryParameter("showtopic", topic).addQueryParameter("st", "20").build()
            open(PageKey(PageKind.Topic, url.toString()))
            await("#21")
            val before = topicResponses()
            swipeReaderDown()
            withTimeout(15_000) {
                while (topicResponses() <= before) delay(200)
            }
            await("#21")
            Log.i("ForumControls", "Real pull-to-refresh refreshed the news cache and reloaded the live topic")
        } finally {
            if (previous == null) app.history.remove(account.id, topic) else app.history.put(previous)
        }
    }

    private fun topicResponses(): Int = shellOutput(
        "logcat -d --pid=${android.os.Process.myPid()} -s FourPda:D",
    ).lineSequence().count { "Topic response" in it }

    @Test fun opensForumTabsAndResumesFromFavoriteCard(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("forumControls4pda") == "true")
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        val http = SiteHttp(pageClient(account.http))
        val favorites = requireNotNull(parseFavorites((http.get(favoritesUrl.toString()) as FetchResult.Ok).page))
        val previousChoice = app.preferences.favoriteOpening().first()
        var topic: String? = null
        var previous: TopicVisit? = null
        try {
            app.startActivity(Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            click("Форум")
            await("Android")
            click("QMS")
            awaitSelectedTab("QMS")
            click("Форум")
            click("Упоминания")
            awaitSelectedTab("Упоминания")
            click("История")
            awaitSelectedTab("История")
            app.preferences.writeFavoriteOpening(FavoriteOpening.Resume)
            click("Избранное")
            awaitMatching("loaded favorites") { it.matches("Фильтры") && it.isEnabled && it.isVisibleToUser }

            val visible = awaitMatching("favorite topic") { node ->
                node.isVisibleToUser && !Rect().also(node::getBoundsInScreen).isEmpty &&
                    favorites.items.any { it.entry.key.kind == PageKind.Topic && node.matches(it.entry.title) }
            }
            val item = favorites.items.first { visible.matches(it.entry.title) }
            val id = requireNotNull(topicId(item.entry.key.url))
            topic = id
            previous = app.history.get(account.id, id)
            val actual = (http.get(item.entry.key.url) as FetchResult.Ok).page
            val posts = Jsoup.parse(actual.html).select(".post_body[id]")
            val first = posts.first()!!.id().removePrefix("post-main-")
            val post = posts[3].id().removePrefix("post-main-")
            val where = Site.link(actual.url, actual.url)!!.newBuilder().fragment("entry$post").build().toString()
            app.history.put(TopicVisit(account.id, id, item.entry.title, where, System.currentTimeMillis()))
            instrument.uiAutomation.waitForIdle(400, 8000)
            click(item.entry.title)
            await("Действия с сообщением")
            awaitPostAtTop(post)
            Log.i("ForumControls", "Favorite card opened saved post $post with the default opening behavior")
            click("Назад")
            awaitSelectedTab("Избранное")
            instrument.uiAutomation.waitForIdle(400, 8000)
            tapVisibleLabel("Настройки")
            await("Открывать темы из избранного")
            tapVisibleLabel("Открывать темы из избранного")
            tapVisibleLabel("К первому сообщению")
            withTimeout(5_000) { app.preferences.favoriteOpening().first { it == FavoriteOpening.First } }
            click("Избранное")
            click(item.entry.title)
            await("Действия с сообщением")
            awaitPostAtTop(first)
            Log.i("ForumControls", "Favorite card honored the explicit first-post setting")
        } finally {
            app.preferences.writeFavoriteOpening(previousChoice)
            topic?.let { id ->
                if (previous == null) app.history.remove(account.id, id) else app.history.put(requireNotNull(previous))
            }
        }
    }

    private suspend fun awaitPostAtTop(id: String) {
        var top = "null"
        repeat(40) {
            top = evaluateTopic("document.getElementById('entry$id')?.getBoundingClientRect().top ?? null")
            if (top.toDoubleOrNull()?.let { it in -3.0..18.0 } == true) return
            delay(200)
        }
        error("Post $id was not at the top: offset=$top, first visible=${visibleTopicPost()}")
    }

    @Test fun searchesFromProfile(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("forumRead") == "true")
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        val http = SiteHttp(pageClient(account.http))
        open(Site.profile(account.id))
        for (posts in listOf(true, false)) {
            val query = SearchQuery("", account.name, null, null, true, if (posts) "pst" else "all", "dd", posts, account.id)
            val titles = searchForum(http, query.url()).entries.map { it.title }
            check(titles.isNotEmpty())
            await("Написать в QMS")
            click(if (posts) "Сообщения" else "Темы")
            await("Параметры")
            awaitMatching("profile results, posts=$posts") { it.text?.toString() in titles }
            back()
        }
        await("Написать в QMS")
    }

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

        tapVisibleLabel(avatarLabel)
        await("Действия с профилем")
        await(nick)
        back()
        tapVisibleLabel(nick)
        await("Действия с профилем")
        await(nick)
        Log.i("PostAuthor", "The real avatar and nick opened the same profile. Reputation: $reputation")

        val expected = (app.forumPages(account).refresh(reputationPage(member)) as RefreshResult.Content).value as Page.Reputation
        val first = expected.items.first()
        back()
        tapVisibleLabel(reputationLabel)
        await("Получена")
        val score = expected.title.substringAfterLast(nick).trim()
        check(score.startsWith("[") && score.endsWith("]"))
        await("$nick $score")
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
            awaitSelectedTab("Форум")
            click("История")
            click(saved.title)
            await("Действия с сообщением")
            withTimeout(12_000) {
                while (visibleTopicPost() != target) delay(200)
            }
            Log.i("TopicPosition", "Restored post $target on page 2 from forum history in a fresh activity task")
            click("Следующая страница")
            await("#41")
            back()
            await("#21")
            click("Следующая страница")
            await("#41")
            instrument.uiAutomation.waitForIdle(400, 8000)
            click("Следующая страница")
            await("#61")
            click("Назад")
            awaitSelectedTab("История")
            await(saved.title)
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
        val enriched = withTimeout(30_000) {
            var page = repo.topicSignatures(key, response.url, original)
            while (page.signaturePosts.isEmpty()) {
                delay(700)
                page = repo.topicSignatures(key, response.url, original)
            }
            page
        }
        val posts = Jsoup.parseBodyFragment(enriched.html).select("section.forum-post")
        check(posts.size > 1 && posts.all { it.children().any { node -> node.hasClass("post-header") } })
        check(posts.any { it.selectFirst(".post-byline small") != null && it.selectFirst(".post-byline span") != null })
        val signatures = posts.count { it.selectFirst("footer.post-signature") != null }
        check(signatures > 0) { "No signatures attached to the mobile posts of a live topic" }
        Log.i("TopicPresentation", "Matched $signatures signatures to ${posts.size} posts in DNS Club")
        val signed = posts.filter { it.selectFirst("footer.post-signature") != null }
            .minBy { it.selectFirst(".post-text")?.text()?.length ?: Int.MAX_VALUE }
        open(key)
        await("Действия с сообщением")
        evaluateTopic("document.querySelector('#${signed.id()} a.post-menu').click()")
        await("Подпись автора")
        val selector = "#${signed.id()} > footer.post-signature"
        withTimeout(12_000) {
            while (evaluateTopic("Boolean(document.querySelector('$selector'))") != "true") delay(200)
        }
        check(evaluateTopic("getComputedStyle(document.querySelector('$selector')).display") == "\"none\"")
        click("Подпись автора")
        awaitMatching("expanded signature") { it.matches("Подпись автора") && it.isVisibleToUser }
        check(evaluateTopic("document.querySelector('$selector details').open") == "true")
        Log.i("TopicPresentation", "Signature was hidden until it was opened from the post menu")

        val topic = PageKey(PageKind.Topic, Site.HOME + "forum/index.php?showtopic=1116225&st=20")
        val previous = app.preferences.themeChoice().first()
        try {
            for ((choice, header) in listOf(
                ThemeChoice.Light to 0xFFFFFFFF.toInt(),
                ThemeChoice.Dark to 0xFF14161B.toInt(),
                ThemeChoice.Amoled to 0xFF000000.toInt(),
            )) {
                app.preferences.writeTheme(choice)
                open(topic)
                awaitMatching("page 2 title") { it.text?.toString()?.startsWith("Стр. 2 /") == true }
                await("#21")
                await("Действия с сообщением")
                if (args.getString("topicScreenshots") == "true") captureTopicTheme(choice, header)
            }
        } finally {
            app.preferences.writeTheme(previous)
        }
    }

    private suspend fun captureTopicTheme(choice: ThemeChoice, header: Int) {
        val expected = "rgb(${android.graphics.Color.red(header)}, ${android.graphics.Color.green(header)}, ${android.graphics.Color.blue(header)})"
        withTimeout(10_000) {
            while (true) {
                val color = evaluateTopic("document.querySelector('.post-header') && getComputedStyle(document.querySelector('.post-header')).backgroundColor")
                    .removeSurrounding("\"")
                if (color != expected) {
                    delay(200)
                    continue
                }
                val bitmap = instrument.uiAutomation.takeScreenshot()
                try {
                    val left = bitmap.width / 5
                    val right = bitmap.width * 4 / 5
                    var pixels = 0
                    var matching = 0
                    for (y in bitmap.height / 4 until bitmap.height * 3 / 4 step 8) {
                        for (x in left until right step 8) {
                            pixels++
                            if (bitmap.getPixel(x, y) == header) matching++
                        }
                    }
                    // A single matching row could be the toolbar while the old WebView was still visible.
                    if (matching in pixels / 3 until pixels * 99 / 100) {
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
        await("Вкладки")
        await("Найти на странице")
        click("Меню темы")
        await("Вложения темы")
        await("Ответить")
        await("Избранное")
        await("Заметки темы  ›")
        await("Поиск по теме")
        back()
        await("Первая страница")
        awaitMatching("last page available") { it.matches("Последняя страница") && it.isEnabled }
        click("Следующая страница")
        awaitMatching("page in reader header") { it.text?.toString()?.matches(Regex("Стр. 2 / [0-9]+|Стр. 2")) == true }
        click("К странице")
        await("Перейти на страницу")
        click("Отмена")
        click("Первая страница")
        await("#1")
        instrument.uiAutomation.waitForIdle(500, 8000)
        tapVisibleLabel("Действия с сообщением")
        await("Ссылка на сообщение")
        await("Заметка")
        click("Закрыть")
        evaluateTopic("document.querySelector('.post-actions a').scrollIntoView({block: 'center'})")
        tapVisibleLabel("Плохо")
        await("Оценить сообщение?")
        click("Отмена")
        tapVisibleLabel("Хорошо")
        await("Оценить сообщение?")
        click("Отмена")
        tapVisibleLabel("Цитировать")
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

        val extraName = "extra-" + SystemClock.elapsedRealtime() + ".txt"
        val extra = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, extraName)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
        }))
        requireNotNull(resolver.openOutputStream(extra)).use { it.write("Second file".toByteArray()) }
        try {
            open(key)
            await("Быстрый ответ")
            click("Быстрый ответ")
            await("Развернуть редактор")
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
            click("Развернуть редактор")
            await("Ответ в теме")
            awaitMatching("expanded draft") { isEditor(it) && it.text.toString() == expectedBody }
            click("Предпросмотр")
            await("Редактор")
            awaitMatching("rendered preview") { it.text?.toString()?.contains("Bold") == true && it.className != "android.widget.EditText" }
            click("Редактор")
            attachDocument(fileName)
            await(fileName)
            attachDocument(extraName)
            await(extraName)
            click("Меню редактора")
            click("Сохранить черновик")
            await("Быстрый ответ")
            val saved = requireNotNull(app.drafts.get(account.id, draftKey))
            check(saved.body == expectedBody)
            check(saved.attachmentUri.draftPaths().size == 2)
            click("Меню темы")
            click("Ответить")
            await(fileName)
            await(extraName)
            click("Предпросмотр")
            awaitMatching("restored preview") { it.text?.toString()?.contains("Bold") == true && it.className != "android.widget.EditText" }
            click("Редактор")
            click("Убрать файл $fileName")
            await(extraName)
            click("Убрать файл $extraName")
            withTimeout(5000) { while (app.drafts.get(account.id, draftKey)?.attachmentUri != null) delay(150) }
            click("Меню редактора")
            click("Сохранить черновик")
            await("Быстрый ответ")
            val updated = requireNotNull(app.drafts.get(account.id, draftKey))
            check(updated.body == saved.body && updated.attachmentUri == null)
            evaluateTopic("document.querySelector('.post-actions a[href*=fp_nick]').scrollIntoView({block:'center'})")
            evaluateTopic("document.querySelector('.post-actions a[href*=fp_nick]').click()")
            await("Ответ в теме")
            awaitMatching("address after saved draft") {
                isEditor(it) && it.refresh() && it.text.toString().startsWith(expectedBody + "\n[b]") && it.text.toString().endsWith("[/b], ")
            }
            click("Меню редактора")
            click("Сохранить черновик")
            await("Быстрый ответ")
            val addressed = requireNotNull(app.drafts.get(account.id, draftKey))
            check(addressed.body.startsWith(expectedBody + "\n[b]"))
        } finally {
            app.drafts.remove(account.id, draftKey)
            resolver.delete(extra, null, null)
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

    private fun attachDocument(fileName: String, button: String = "Прикрепить файл") {
        click(button)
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
        val drafts = io.github.shurshick.fourpdaplus.ui.QmsDrafts()
        drafts.selectSession(account)
        val local = drafts.field(key)
        local.edit { append("private") }
        check(drafts.field(qmsPage("1", "1")).text.isEmpty())
        drafts.selectSession(account)
        check(drafts.field(key) === local)
        drafts.selectSession(null)
        drafts.selectSession(account)
        check(drafts.field(key).text.isEmpty())
        val before = (repo.refresh(key) as RefreshResult.Content).value as Page.QmsChat
        check(before.canReply && before.messages.isNotEmpty())
        open(key)
        await("Меню диалога")
        await("Отправить")
        if (before.removableItems().isNotEmpty()) {
            click("Меню диалога")
            click("Удалить сообщение…")
            await("Выберите сообщение")
            click("Отмена")
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val resolver = app.contentResolver
            val name = "qms-local-" + SystemClock.elapsedRealtime() + ".txt"
            val uri = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            }))
            try {
                requireNotNull(resolver.openOutputStream(uri)).use { it.write("Local only".toByteArray()) }
                attachDocument(name, "Прикрепить файлы")
                await(name)
                awaitMatching("media without text") { it.matches("Отправить") && it.isEnabled }
                click("Убрать файл $name")
            } finally { resolver.delete(uri, null, null) }
        }
        val field = awaitMatching("QMS editor", ::isEditor)
        awaitMatching("empty after removing media") { it.matches("Отправить") && !it.isEnabled }
        check(field.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        awaitMatching("focused QMS editor") { isEditor(it) && it.isFocused }
        setEditorText("Local draft")
        awaitMatching("QMS draft") { isEditor(it) && it.refresh() && it.text?.toString() == "Local draft" }
        awaitMatching("send available") { it.matches("Отправить") && it.refresh() && it.isEnabled }
        fun responses() = shellOutput("logcat -d --pid=${android.os.Process.myPid()} -s FourPda:D")
            .lineSequence().count { "Qms response" in it }
        val count = responses()
        evaluateTopic("window.scrollTo(0,0)")
        swipeReaderDown()
        withTimeout(15_000) { while (responses() <= count) delay(200) }
        if (app.preferences.data.first()[io.github.shurshick.fourpdaplus.ui.chatInterval] == null) {
            val refreshed = responses()
            withTimeout(24_000) { while (responses() <= refreshed) delay(300) }
        }
        awaitMatching("composer enabled again") { it.matches("Отправить") && it.refresh() && it.isEnabled }
        awaitMatching("draft after refresh") { isEditor(it) && it.refresh() && it.text?.toString() == "Local draft" }
        click("Назад")
        await("Форум")
        open(key)
        await("Меню диалога")
        val restored = awaitMatching("draft after closing dialog") {
            isEditor(it) && it.refresh() && it.text?.toString() == "Local draft"
        }
        check(restored.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        setEditorText("")
        awaitMatching("cleared QMS field") { isEditor(it) && it.refresh() && it.text.isNullOrEmpty() }
        awaitMatching("send unavailable") { it.matches("Отправить") && it.refresh() && !it.isEnabled }
        click("Меню диалога")
        await("Профиль собеседника")
        click("Найти на странице")
        await("Закрыть поиск")
        awaitMatching("focused search") { isEditor(it) && it.isFocused }
        setEditorText("zzzznomatch98765")
        await("Нет")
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
        await("Быстрый ответ")
        click("Следующая страница")
        awaitMatching("second topic page") { it.text?.toString()?.matches(Regex("Стр. 2 / [0-9]+|Стр. 2|2 из [0-9]+|Страница 2")) == true }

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
            clickMatching("saved topic") { it.text?.toString()?.contains("POCO F8 Ultra") == true }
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

    @Test fun scrollsTopicWithVolumeKeys(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("volume4pda") == "true")
        val key = booleanPreferencesKey("reading.volumeScroll")
        val original = app.preferences.data.first()[key]
        try {
            app.preferences.edit { it[key] = true }
            open(PageKey(PageKind.Topic, forumHome.newBuilder().addQueryParameter("showtopic", "1116225")
                .addQueryParameter("st", "20").build().toString()))
            await("#21")
            withTimeout(12_000) {
                while (true) {
                    var handled = false
                    instrument.runOnMainSync {
                        val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                            .single() as MainActivity
                        if (activity.volumeReader?.hasWindowFocus() == true) {
                            handled = activity.onKeyDown(android.view.KeyEvent.KEYCODE_VOLUME_DOWN, android.view.KeyEvent(
                                android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_VOLUME_DOWN))
                        }
                    }
                    if (handled) break
                    delay(100)
                }
                while (evaluateTopic("window.scrollY > 50") != "true") delay(100)
            }
        } finally {
            app.preferences.edit { if (original == null) it.remove(key) else it[key] = original }
        }
    }

    @Test fun preparesNewThreadMediaWithoutSending(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("newMedia") == "true")
        assumeTrue(android.os.Build.VERSION.SDK_INT >= 29)
        app.auth.restore()
        requireNotNull(app.auth.account.value)
        val resolver = app.contentResolver
        val name = "image-" + SystemClock.elapsedRealtime() + ".png"
        val uri = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
        }))
        try {
            val image = Bitmap.createBitmap(32,32, Bitmap.Config.ARGB_8888)
            image.eraseColor(android.graphics.Color.CYAN)
            requireNotNull(resolver.openOutputStream(uri)).use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            image.recycle()
            open(qmsPage("2388524"))
            click("Новый диалог")
            attachDocument(name, "Прикрепить файлы")
            await(name)
            await("Отправить с файлами")
            click("Убрать файл $name")
            await("Отправить")
            click("Тема")
            setEditorText("Тестовая тема")
            click("Сообщение")
            setEditorText("Локальный черновик")
            awaitMatching("ready to send") { it.matches("Отправить") && it.isEnabled }
            click("Отмена")
            click("Продолжить")
            awaitMatching("restored draft") { it.text?.toString() == "Локальный черновик" }
            click("Отмена")
            click("Удалить")
            await("Новый диалог")
        } finally { resolver.delete(uri, null, null) }
    }

    @Test fun readsUploadControls(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("uploadControls") == "true")
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        val http = SiteHttp(pageClient(account.http))
        val page = (http.get(Site.HOME + "forum/index.php?showtopic=1116225") as FetchResult.Ok).page
        val topic = FourPdaParser(account.id).parse(PageKey(PageKind.Topic, page.url), page) as Page.Reader
        val forum = requireNotNull(Site.link(page.url, requireNotNull(topic.forum).url)?.queryParameter("showforum"))
        val source = (http.get(Site.HOME + "forum/index.php?act=post&f=$forum&do=reply_post&t=1116225") as FetchResult.Ok).page
        val form = requireNotNull(parsePostForm(source))
        val doc = Jsoup.parse(source.html)
        check(form.fileField == "FILE_UPLOAD[]")
        check(doc.selectFirst("input[name=forum-attach-files]") != null)
        val index = (http.get(qmsPage("2388524").url) as FetchResult.Ok).page
        val create = Jsoup.parse(index.html).select("form:has(input[value=create-thread]) [name]")
        check(create.any { it.attr("name") == "attaches" })
        val dialogs = (app.forumPages(account).refresh(qmsPage("2388524")) as RefreshResult.Content).value as Page.Listing
        val key = dialogs.entries.single { it.title == "Проверка FourPDA+" }.key
        val chat = (qmsChatPage(http, requireNotNull(Site.link(key.url,key.url))) as FetchResult.Ok).page
        val fields = Jsoup.parse(chat.html).select("form:has(textarea[name=message]) [name]").eachAttr("name")
        check("message" in fields && "attaches" in fields)
        val keyTopic = PageKey(PageKind.Topic, page.url)
        val allowed = app.forumPages(account).moderation("1116225", moderationUrl("1116225",500,0)) != null
        open(keyTopic)
        await("Меню темы")
        click("Меню темы")
        click("Участники  ›")
        click("Куратор темы")
        if (allowed) await("Инверсия") else awaitMatching("no moderation form") {
            it.text?.toString()?.contains("не вернул форму куратора") == true
        }
        click("Закрыть")
        await("Меню темы")
    }

    @Test fun readsRepForm(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("rep4pda") == "true")
        app.auth.restore()
        val account = requireNotNull(app.auth.account.value)
        val http = SiteHttp(pageClient(account.http))
        val page = (http.get(Site.HOME + "forum/index.php?showtopic=1116225") as FetchResult.Ok).page
        val key = PageKey(PageKind.Topic, page.url)
        val topic = FourPdaParser(account.id).parse(key, page) as Page.Reader
        check(topic.reputationActions.isNotEmpty())
        for (increase in listOf(true, false)) {
            val action = topic.reputationActions.first { it.increase == increase }
            val source = (http.get(action.url) as FetchResult.Ok).page
            val form = Jsoup.parse(source.html,source.url).selectFirst("form:has([name=message])")
            Log.i("FormTest", "fields=" + form?.select("[name]")?.eachAttr("name") + " type=" +
                form?.selectFirst("input[name=type]")?.attr("value")?.take(6) + " method="+form?.attr("method"))
            checkNotNull(reputationForm(action,source))
        }
        open(key)
        await("#1")
        instrument.uiAutomation.waitForIdle(500, 8000)
        tapVisibleLabel("Действия с сообщением")
        click("Повысить репутацию")
        await("Причина")
        click("Отмена")
        await("Меню темы")
    }

    @Test fun opensNewsSearchWithBrowserChallenge(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("searchUi") == "true")
        val key = newsSearch("смартфон").let { it.copy(url = it.url.replace("/news/?", "/?")) }
        val results = app.pages.localNews("смартфон")
        open(key)
        await("Искать в браузере")
        await(results.title)
        await(results.entries.firstOrNull()?.title ?: requireNotNull(results.emptyMessage))
        Log.i("ForumControls", "Search challenge: ${results.entries.size} local matches")
    }

    @Test fun searchesNews(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("news4pda") == "true")
        val key = newsSearch("смартфон")
        val result = SiteHttp().get(key.url)
        check(result is FetchResult.Ok) { (result as FetchResult.Failed).failure.toString() }
        val listing = FourPdaParser().parse(key, result.page) as Page.Listing
        check(listing.entries.isNotEmpty())
        val next = requireNotNull(listing.next)
        val second = SiteHttp().get(next.url) as FetchResult.Ok
        val more = FourPdaParser().parse(next, second.page) as Page.Listing
        check(more.entries.isNotEmpty() && listing.entries.first().key != more.entries.first().key)
        Log.i("ForumControls", "Live search: ${listing.entries.size} + ${more.entries.size} results")
        app.startActivity(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        click("Поиск новостей")
        check(awaitMatching("news search", ::isEditor).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        setEditorText("смартфон")
        click("Искать на всём сайте")
        await(listing.title)
        await(listing.entries.first().title)
        click(listing.entries.first().title)
        await("Статья")
    }

    @Test fun opensHomeSections(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("home4pda") == "true")
        app.startActivity(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        await("FourPDA+")
        await("Все новости")
        click("Все новости")
        await("Новости")
        click("Назад")
        await("FourPDA+")
        click("DevDB")
        await("Назад")
        await("Смартфоны")
        click("Назад")
        await("FourPDA+")
        click("QMS")
        awaitSelectedTab("QMS")
        click("Избранное")
        click("Заметки")
        click("Добавить заметку")
        await("Новая заметка")
        clickMatching("note title") { isEditor(it) }
        setEditorText("Тестовая заметка")
        lateinit var oldActivity: android.app.Activity
        instrument.runOnMainSync {
            oldActivity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).single()
            oldActivity.recreate()
        }
        withTimeout(20_000) {
            while (!oldActivity.isDestroyed) delay(100)
        }
        awaitMatching("note after activity recreation") { it.text?.toString() == "Тестовая заметка" }
        click("Отмена")
        click("Продолжить")
        awaitMatching("unchanged note") { it.text?.toString() == "Тестовая заметка" }
        click("Отмена")
        click("Закрыть")
        await("Добавить заметку")
        click("Назад")
        awaitSelectedTab("Избранное")
        click("Сохранённые страницы")
        await("Открыть HTML")
        click("Назад")
        awaitSelectedTab("Избранное")
        click("Главная")
        await("FourPDA+")
    }

    @Test fun browsesDevicesInTabsAndReadsNews(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("devices4pda") == "true")
        val http = SiteHttp()
        suspend fun read(key: PageKey): Page {
            val response = http.get(key.url) as FetchResult.Ok
            return requireNotNull(FourPdaParser().parse(key, response.page))
        }
        for (type in deviceTypes.keys) {
            val brands = read(PageKey(PageKind.Devices, Site.HOME+"devdb/$type/all")) as Page.Listing
            check(brands.entries.isNotEmpty())
            Log.i("DevicesLive", "$type brands: "+brands.entries.size)
        }
        val longCard = read(PageKey(PageKind.Device, Site.HOME + "devdb/xiaomi_redmi_note_4x")) as Page.Reader
        check("Отзывы 21–40" in longCard.html && "Оценки автора" in longCard.html)
        val model = PageKey(PageKind.Device, Site.HOME+"devdb/xiaomi_14")
        val html = (read(model) as Page.Reader).html
        check(html.contains("Прошивки") && html.contains("Отзывы") && html.contains("showtopic="))
        val feed = read(PageKey(PageKind.Feed, Site.HOME+"reviews/smartphones/")) as Page.Listing
        check(feed.next != null)
        app.startActivity(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        click("DevDB")
        await("Назад")
        click("Смартфоны")
        fun filter(value: String) {
            val editor = awaitMatching("catalog search", ::isEditor)
            check(editor.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            setEditorText(value)
        }
        filter("Xiaomi")
        clickMatching("Xiaomi") { it.matches("Xiaomi") && !isEditor(it) && it.packageName == app.packageName }
        awaitMatching("Xiaomi models") { it.text?.toString()?.startsWith("Xiaomi · ") == true }
        filter("Xiaomi 14")
        clickMatching("Xiaomi 14") { it.matches("Xiaomi 14") && !isEditor(it) && it.packageName == app.packageName }
        await("Меню страницы")
        withTimeout(12_000) {
            while (evaluateTopic("document.body.innerText.includes('Прошивки')") != "true") delay(200)
        }
        withTimeout(12_000) {
            while (evaluateTopic("Boolean(document.querySelector('.overview a img'))") != "true") delay(150)
        }
        evaluateTopic("document.querySelector('.overview a').click()")
        awaitMatching("loaded photo") { it.matches("Сохранить копию PNG") && it.isEnabled }
        click("Сохранить копию PNG")
        val field = awaitMatching("PNG file name") {
            it.packageName?.toString()?.endsWith("documentsui") == true &&
                it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
        }
        check(field.text.toString() == "FourPDA.png")
        val name = "FourPDA-photo-" + SystemClock.elapsedRealtime() + ".png"
        val path = "/sdcard/Download/$name"
        check(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, name)
        }))
        try {
            clickMatching("save PNG") {
                it.text?.toString()?.let { label -> label.equals("Save", true) || label.equals("Сохранить", true) } == true
            }
            await("Закрыть фото")
            withTimeout(10_000) {
                while (!shellOutput("tail -c 8 $path").startsWith("IEND")) delay(250)
            }
            check(shellOutput("head -c 8 $path").contains("PNG"))
        } finally {
            shellOutput("rm -f $path")
        }
        click("Закрыть фото")
        click("Вкладки")
        click("Новая вкладка")
        click("Настройки")
        click("Чтение и лента")
        await("Компактные новости")
        click("Вкладки")
        clickMatching("device tab") { it.text?.toString()?.startsWith("Xiaomi 14") == true }
        await("Меню страницы")
        withTimeout(12_000) {
            while (evaluateTopic("document.body.innerText.includes('Прошивки')") != "true") delay(200)
        }
        click("Назад")
        awaitMatching("restored model filter") { isEditor(it) && it.text?.toString() == "Xiaomi 14" }
        click("Вкладки")
        click("Закрыть вкладку 2")
        click("Готово")
        awaitMatching("filter after tab close") { isEditor(it) && it.text?.toString() == "Xiaomi 14" }
        open(feed.entries.first().key)
        await("Комментарии")
        click("Комментарии")
        awaitMatching("visible comment") { it.text?.toString() == "Комментарии" && it.isVisibleToUser }
        check(evaluateTopic("document.querySelectorAll('.news-comment').length").toInt() > 0)
    }

    @Test fun backgroundDownloadSurvivesClosingScreen(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("background4pda") == "true")
        assumeTrue(android.os.Build.VERSION.SDK_INT >= 29)
        app.auth.restore()
        app.startActivity(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        await("Настройки")
        val gate = java.util.concurrent.CountDownLatch(1)
        val payload = "FourPDA".repeat(10000)
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            if (!gate.await(15, java.util.concurrent.TimeUnit.SECONDS)) throw java.io.IOException()
            okhttp3.Response.Builder().request(chain.request()).code(200).message("OK")
                .protocol(okhttp3.Protocol.HTTP_1_1).body(payload.toResponseBody()).build()
        }.build()
        val file = requireNotNull(attachmentLink(Site.HOME, "/forum/dl/post/12345/background-test.txt", ""))
        val session = withContext(Dispatchers.Main) {
            io.github.shurshick.fourpdaplus.ui.AttachmentSession(app, null, file, app.downloads, app.http,
                AttachmentDownloader(client)).also {
                it.select(file, "test") { error("unexpected picker") }
                check(it.background())
                it.closeIfUnused()
            }
        }
        try {
            withTimeout(10000) {
                val manager = app.getSystemService(android.app.NotificationManager::class.java)
                if (manager.areNotificationsEnabled()) {
                    while (manager.activeNotifications.none { it.id == 6201 }) delay(100)
                } else delay(800)
            }
            instrument.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
            gate.countDown()
            val end = withTimeout(15000) { session.state.first { !it.busy } }.transfer
            check(end is io.github.shurshick.fourpdaplus.ui.Transfer.Done) { "Unexpected transfer: $end" }
            check(app.contentResolver.openInputStream(end.download.uri)?.bufferedReader()?.use { it.readText() } == payload)
            withTimeout(5000) { while (withContext(Dispatchers.Main) { app.backgroundDownload != null }) delay(100) }
        } finally {
            gate.countDown()
            val done = session.state.value.transfer as? io.github.shurshick.fourpdaplus.ui.Transfer.Done
            done?.let { app.contentResolver.delete(it.download.uri, null, null) }
        }
    }

    @Test fun checksPublishedUpdateWithoutInstalling(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("releaseCheck") == "true")
        val release = requireNotNull(checkRelease(true))
        check(release.url.endsWith(".apk") && release.url.startsWith(REPOSITORY_URL))
        if (InstrumentationRegistry.getArguments().getString("fetchApk") == "true") {
            var progress = 0
            val file = release.fetchApk(app) { progress = it }
            try {
                check(progress == 100 && file.length() == release.size)
                val uri = androidx.core.content.FileProvider.getUriForFile(app, app.packageName + ".images", file)
                check(app.contentResolver.openInputStream(uri)?.use { it.read() } == 80)
            } finally { file.delete() }
        }
        Log.i("ReleaseCheck", "GitHub APK available: "+release.name)
    }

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

    private fun swipeReaderDown() {
        val viewer = awaitMatching("reader WebView") { it.className?.toString() == "android.webkit.WebView" && it.isVisibleToUser }
        swipeDown(viewer)
    }

    private fun swipeDown(viewer: AccessibilityNodeInfo) {
        val rect = Rect().also(viewer::getBoundsInScreen)
        val start = rect.top + rect.height() / 7
        val end = rect.top + rect.height() * 3 / 5
        val down = SystemClock.uptimeMillis()
        for (step in 0..24) {
            val action = when (step) {
                0 -> MotionEvent.ACTION_DOWN
                24 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                rect.exactCenterX(), start + (end - start) * step / 24f, 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            try { check(instrument.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
            if (step < 24) SystemClock.sleep(16)
        }
    }

    private fun tapVisibleLabel(label: String) {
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
        checkNotNull(findMatching(50) { candidate ->
            if (!candidate.isVisibleToUser || !predicate(candidate)) return@findMatching false
            var node: AccessibilityNodeInfo? = candidate
            while (node != null && !node.isClickable) node = node.parent
            node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }) { "Unable to open $label" }
    }

    private fun setEditorText(text: String) {
        instrument.waitForIdleSync()
        val editor = awaitMatching("active input") { isEditor(it) && it.refresh() && it.isFocused }
        check(editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }))
    }

    private fun isEditor(node: AccessibilityNodeInfo): Boolean =
        node.packageName?.toString() == app.packageName &&
            node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }

    private fun await(label: String) = awaitMatching(label) { it.matches(label) }

    private fun awaitSelectedTab(label: String) = awaitMatching("selected $label tab") {
        it.matches(label) && (it.isSelected || it.parent?.isSelected == true)
    }

    private fun AccessibilityNodeInfo.matches(label: String): Boolean =
        text?.toString() == label || contentDescription?.toString() == label

    private fun awaitMatching(label: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo =
        findMatching(42, predicate) ?: error("Missing $label")

    private fun findMatching(attempts: Int, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (predicate(node)) return node
            return (0 until node.childCount).firstNotNullOfOrNull { i -> node.getChild(i)?.let(::find) }
        }
        repeat(attempts) { attempt ->
            // After a root navigation Compose can reuse the same window and Android serves stale nodes.
            if (attempt > 0 && android.os.Build.VERSION.SDK_INT >= 33) instrument.uiAutomation.clearCache()
            val root = instrument.uiAutomation.rootInActiveWindow
            val match = root?.let(::find)
            if (match != null) return match
            SystemClock.sleep(275)
        }
        return null
    }
}

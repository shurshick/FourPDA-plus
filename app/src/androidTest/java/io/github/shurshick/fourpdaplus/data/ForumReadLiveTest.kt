package io.github.shurshick.fourpdaplus.data

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import io.github.shurshick.fourpdaplus.FourPdaApp
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

class ForumReadLiveTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as FourPdaApp

    private suspend fun session(): ForumAccount {
        assumeTrue(InstrumentationRegistry.getArguments().getString("forumRead") == "true")
        app.auth.restore()
        return requireNotNull(app.auth.account.value)
    }

    @Test fun searchTopicTitles(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("titleSearch") == "true")
        val http = SiteHttp(pageClient(session().http))
        val first = searchForum(http, SearchQuery("Xiaomi", "", null, null, true, "top", "dd", false).url())
        check(first.entries.any { it.title.contains("Xiaomi", ignoreCase = true) })
        val more = searchForum(http, requireNotNull(first.next))
        check(more.entries.any { entry -> first.entries.none { it.key == entry.key } })
        Log.i("ForumRead", "Topic titles: ${first.entries.size} + ${more.entries.size}")
    }

    @Test fun forumDirectories(): Unit = runBlocking {
        val account = session()
        val http = SiteHttp(pageClient(account.http))
        val parser = FourPdaParser(account.id)
        val failures = mutableListOf<String>()
        suspend fun page(key: PageKey, client: SiteHttp = http) {
            val result = client.get(key.url)
            val parsed = (result as? FetchResult.Ok)?.let { parser.parse(key, it.page) }
            val count = when (parsed) {
                is Page.Listing -> parsed.entries.size
                is Page.Reader -> parsed.html.length
                is Page.Reputation -> parsed.items.size
                is Page.Profile -> parsed.value.name.length
                else -> 0
            }
            Log.i("ForumRead", key.kind.name + " count=" + count)
            if (count == 0) failures += key.kind.name + " " + (result as? FetchResult.Failed)?.failure
        }
        page(PageKey(PageKind.Rules, Site.HOME + "forum/index.php?act=boardrules"), SiteHttp())
        page(Site.leaders)
        page(Site.profile(account.id))
        page(reputationPage(account.id))
        page(PageKey(PageKind.Writers, Site.HOME + "forum/index.php?act=Stats&CODE=who&t=1116225"))
        check(failures.isEmpty()) { failures.joinToString() }
    }
}

package io.github.shurshick.fourpdaplus.data

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.jsoup.Jsoup
import java.io.File

class PublicSiteSmokeTest {
    @Test
    fun readsPublicForumAndTopic() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("live4pda") == "true")
        val section = Site.forum(args.getString("forumId") ?: "320")
        val topic = PageKey(PageKind.Topic, Site.HOME + "forum/index.php?showtopic=1116225")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val failures = mutableListOf<String>()
        for (key in listOf(Site.allNews, section, topic)) {
            when (val result = SiteHttp().get(key.url)) {
                is FetchResult.Failed -> failures += "${key.kind}: ${result.failure}"
                is FetchResult.Ok -> if (FourPdaParser().parse(key, result.page) == null) {
                    val html = Jsoup.parse(result.page.html)
                    val tags = html.select("a[href*=showtopic], a[href*=getnewpost], [class*=post_body], [class*=title]")
                        .take(80).map { node ->
                            JSONObject().put("tag", node.tagName()).put("class", node.className())
                                .put("parent", node.parent()?.tagName()).put("parentClass", node.parent()?.className())
                        }
                    File(context.cacheDir, "public-${key.kind.name}.json").writeText(JSONArray(tags).toString(2))
                    failures += "${key.kind}: unknown HTML structure"
                }
            }
        }
        assertTrue(failures.joinToString(), failures.isEmpty())
    }
}

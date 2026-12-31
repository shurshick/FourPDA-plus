package io.github.shurshick.fourpdaplus.data

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class DeviceTest {
    private fun link(path: String) = Site.link(Site.HOME, path)?.let(Site::destination)

    @Test fun canonicalCatalogKeepsTypeAndManufacturer() {
        assertEquals(link("/devdb/phones/poco/all"), link("/devdb/phones/poco"))
        assertNotEquals(link("/devdb/phones/poco"), link("/devdb/phones/xiaomi"))
        assertNotEquals(link("/devdb/phones/poco"), link("/devdb/pad/poco"))
        assertNull(link("/devdb/xiaomi_14/addcomment"))
        assertNull(link("/devdb/phones/select/"))
        assertNull(link("https://example.org/devdb/phones"))
    }

    @Test fun brandsAndModelsAreDistinctAndLinked() {
        val page = Jsoup.parse("""<ul class="word-list"><li><a href="/devdb/phones/xiaomi">Xiaomi (141)</a></li>
            <li><a href="/devdb/phones/xiaomi/all">Xiaomi (141)</a></li>
            <li><a href="/devdb/pad/other">Other</a></li></ul>""", Site.HOME+"devdb/phones/all")
        val item = deviceList(page)!!.entries.single()
        assertEquals("Xiaomi", item.title)
        assertEquals("141", item.metadata)
        val models = Jsoup.parse("""<h1 class="product-name">Xiaomi</h1>
            <div id="device-brand-items-list"><div class="box-holder">
            <a title="Xiaomi 14" href="/devdb/xiaomi_14"><img src="/photo.png"></a>
            <dl class="specifications-row"><dd>Android</dd></dl></div></div>""", item.key.url)
        val model = deviceList(models)!!.entries.single()
        assertEquals(PageKind.Device, model.key.kind)
        assertEquals("Android", model.summary)
        assertEquals(Site.HOME+"photo.png", model.image)
        assertNull(deviceList(Jsoup.parse("<p>error</p>", item.key.url)))
    }

    @Test fun specsAndTopicsExcludeActionsAndScripts() {
        val doc = Jsoup.parse("""<h1 class="product-name">Test</h1><div id="specification">
            <div class="item-info"><dl class="specifications-row"><dt>ОС:</dt><dd>Android</dd></dl></div></div>
            <div id="firmware"><div class="content"><a href="/forum/index.php?showtopic=7">Обновление</a>
            <a href="/devdb/test/want">Действие</a><script>bad()</script></div></div>""", Site.HOME+"devdb/test")
        val html = deviceCard(doc)!!.html
        assertTrue(html.contains("Android") && html.contains("showtopic=7"))
        assertFalse(html.contains("want") || html.contains("bad()"))
    }

    @Test fun separatesReviewPagesAndKeepsOnlyFullTextAndOwnRatings() {
        val review = """<li><div class="text-box"><span class="wo-toggle">Кратко…</span>
            <span class="w-toggle">Полностью</span></div><ul class="reviews-list">
            <li><div class="name">Экран</div><div class="line">Отлично!</div></li></ul></li>"""
        val doc = Jsoup.parse("""<h1 class="product-name">Test</h1><div id="specification">
            <div class="item-info"><dl class="specifications-row"><dt>ОС</dt><dd>Android</dd></dl></div></div>
            <div id="comments"><ul class="reviews">$review${"<li><div class=text-box>Другой</div></li>".repeat(20)}</ul></div>""",
            Site.HOME + "devdb/test")
        val result = Jsoup.parse(deviceCard(doc)!!.html)
        val rows = result.select(".user-review")
        assertEquals(21, rows.size)
        assertEquals("Полностью", rows.first()!!.select("p").text())
        assertEquals("Экран", rows.first()!!.select(".spec span").text())
        assertEquals("Отлично!", rows.first()!!.select(".spec b").text())
        assertEquals(1, result.select(".user-review details").size)
        assertTrue(result.text().contains("Отзыв 21"))
    }

    @Test fun articleKeepsNestedRepliesWithoutRepeatingParent() {
        val key = link("/2026/12/16/464527/")!!
        val html = """<article><h1>Текст</h1></article><div class="comment-box"><ul class="comment-list">
            <li><div id="comment-1"><span class="nickname">Anna</span><div class="content">First</div></div>
            <ul><li><div id="comment-2"><span class="nickname">Max</span><div class="content">Reply</div></div></li></ul>
            </li></ul></div>"""
        val result = FourPdaParser().parse(key, HtmlPage(key.url, html, 1)) as Page.Reader
        assertEquals(2, result.comments)
        val comments = Jsoup.parse(result.html).select(".news-comment")
        assertEquals(2, comments.size)
        assertEquals("Anna", comments[0].select("header").text())
        assertTrue(comments[1].text().contains("Max → Anna"))
    }
}

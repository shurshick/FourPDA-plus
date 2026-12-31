package io.github.shurshick.fourpdaplus.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import org.jsoup.Jsoup

internal enum class Subscription(val wire: String, val label: String) {
    None("none", "Без уведомлений"),
    Delayed("delayed", "Первый раз"),
    Immediate("immediate", "Каждый раз"),
    Daily("daily", "Каждый день"),
    Weekly("weekly", "Каждую неделю"),
}

internal enum class TopicOrder(val wire: String, val label: String) {
    Latest("last_post", "Последнее сообщение"),
    LastAuthor("last_poster_name", "Последний автор"),
    Title("title", "Название"),
    Starter("starter_name", "Автор темы"),
    Created("start_date", "Дата создания"),
    Attachments("topic_hasattach", "Вложения"),
    Replies("posts", "Ответы"),
    Views("views", "Просмотры"),
}

internal enum class TopicFilter(val wire: String, val label: String) {
    All("all", "Все"), Open("open", "Открытые"), Hot("hot", "Горячие"), Polls("poll", "Опросы"),
    Locked("locked", "Закрытые"), Moved("moved", "Перемещённые"),
    Mine("istarted", "Мои темы"), Replied("ireplied", "С моими ответами"),
}

internal data class ListingOptions(
    val order: TopicOrder = TopicOrder.Latest,
    val ascending: Boolean = false,
    val days: Int = 100,
    val filter: TopicFilter = TopicFilter.All,
    val unreadFirst: Boolean = false,
) {
    fun apply(url: HttpUrl): HttpUrl = url.newBuilder()
        .setQueryParameter("sort_key", order.wire)
        .setQueryParameter("sort_by", if (ascending) "A-Z" else "Z-A")
        .setQueryParameter("prune_day", days.toString())
        .setQueryParameter("topicfilter", filter.wire)
        .setQueryParameter("st", "0")
        .build()
}

internal data class Favorite(
    val id: String,
    val entry: Entry,
    val forum: PageKey?,
    val firstUnread: PageKey?,
    val last: PageKey?,
    val pinned: Boolean,
    val subscription: Subscription?,
)

internal data class FavoritesPage(val items: List<Favorite>, val next: HttpUrl?)

internal sealed interface FavoriteChange {
    data class Subscribe(val topic: String, val subscription: Subscription) : FavoriteChange
    data class Pin(val favorite: Favorite) : FavoriteChange
    data class Remove(val favorite: Favorite) : FavoriteChange
}

internal val favoritesUrl = forumHome.newBuilder().addQueryParameter("act", "fav").addQueryParameter("type", "topics").build()

internal fun parseFavorites(page: HtmlPage): FavoritesPage? {
    val current = Site.link(page.url, page.url) ?: return null
    if (current.queryParameter("act") != "fav" || current.encodedPath != forumHome.encodedPath) return null
    val doc = Jsoup.parse(page.html, page.url)
    val rows = doc.select("[data-item-fid]")
    val items = rows.mapNotNull { row ->
        val id = row.attr("data-item-fid").takeIf { it.toLongOrNull()?.let { id -> id > 0 } == true }
            ?: return@mapNotNull null
        fun destination(href: String): PageKey? = Site.link(page.url, href)?.let(Site::destination)
        val anchors = row.select("a[href]")
        val links = anchors.mapNotNull link@{ anchor ->
            val key = destination(anchor.attr("href")) ?: return@link null
            val url = Site.link(key.url, key.url) ?: return@link null
            val text = anchor.text()
            if (text.isBlank() || url.queryParameter("view") in listOf("getnewpost", "getlastpost", "findpost")) null
            else key to text
        }
        val title = links.firstOrNull { it.first.kind == PageKind.Topic }
            ?: links.firstOrNull { it.first.kind == PageKind.Forum } ?: return@mapNotNull null
        val topic = topicId(title.first.url)
        fun jump(view: String): PageKey? = anchors.firstNotNullOfOrNull { anchor ->
            val url = Site.link(page.url, anchor.attr("href")) ?: return@firstNotNullOfOrNull null
            if (topic != null && url.queryParameter("showtopic") == topic && url.queryParameter("view") == view) {
                Site.destination(url)
            } else null
        }
        val forum = anchors.firstNotNullOfOrNull { destination(it.attr("href"))?.takeIf { k -> k.kind == PageKind.Forum } }
        val newer = jump("getnewpost")
        val last = jump("getlastpost")
        val desc = row.selectFirst(".topic_desc, [id^=tid-desc]")?.text().orEmpty()
        val metadata = row.selectFirst(".lastaction, .topic_last, .last_post")?.text().orEmpty()
        Favorite(
            id, Entry(title.first, title.second, desc, metadata, unread = newer != null),
            forum, newer, last, row.attr("data-item-pin") == "1",
            Subscription.entries.firstOrNull { it.wire == row.attr("data-item-track") },
        )
    }.distinctBy(Favorite::id)
    if (items.isEmpty()) {
        if (rows.isNotEmpty() || doc.selectFirst("form#auth, .errorwrap, .error-message") != null) return null
        val knownEmpty = Regex("""нет (?:избранных тем|тем|подписок)|не найдено (?:ни одной темы|тем|подписок)|нет ни одной темы|список избранного пуст|нет данных для отображения""")
            .containsMatchIn(doc.text().lowercase())
        if (!knownEmpty && doc.selectFirst("form:has([name=selectedtids]):has([name=tact])") == null) return null
    }
    val offset = current.queryParameter("st")?.toIntOrNull() ?: 0
    val next = doc.select(".pagination a[href], a[rel=next], .pagelink a, .pagelinklast a, a[href*=st=]")
        .mapNotNull { Site.link(page.url, it.attr("href")) }
        .filter { it.queryParameter("act") == "fav" && it.queryParameter("type") in listOf(null, "topics") }
        .mapNotNull { url -> url.queryParameter("st")?.toIntOrNull()?.takeIf { it > offset } }
        .minOrNull()?.let { current.newBuilder().setQueryParameter("st", it.toString()).build() }
    return FavoritesPage(items, next)
}

internal class FavoritesRepository(
    private val get: suspend (String) -> FetchResult,
    private val signedIn: () -> Boolean,
) {
    private val mutation = Mutex()
    suspend fun topic(id: String): Favorite? = find { topicId(it.entry.key.url) == id }

    suspend fun load(url: HttpUrl): FavoritesPage {
        if (!signedIn()) throw FavoritesFailure(LoadFailure(FailureReason.Forbidden, 0))
        val result = get(url.toString())
        if (!signedIn()) throw FavoritesFailure(LoadFailure(FailureReason.Forbidden, 0))
        return when (result) {
            is FetchResult.Failed -> throw FavoritesFailure(result.failure)
            is FetchResult.Ok -> withContext(Dispatchers.Default) {
                parseFavorites(result.page)
                    ?: throw FavoritesFailure(LoadFailure(FailureReason.Unexpected, result.page.millis, 200))
            }
        }
    }

    suspend fun change(action: FavoriteChange): Unit = mutation.withLock {
        val topic = (action as? FavoriteChange.Subscribe)?.topic
        val old = when (action) {
            is FavoriteChange.Subscribe -> topic(action.topic)
            is FavoriteChange.Pin -> action.favorite
            is FavoriteChange.Remove -> action.favorite
        }
        val target = forumHome.newBuilder().addQueryParameter("act", "fav")
        val operation = when (action) {
            is FavoriteChange.Subscribe -> action.subscription.wire
            is FavoriteChange.Pin -> if (action.favorite.pinned) "unpin" else "pin"
            is FavoriteChange.Remove -> "delete"
        }
        if (action is FavoriteChange.Subscribe && old?.subscription == action.subscription) return@withLock
        if (old == null) {
            check(topic?.toLongOrNull()?.let { it > 0 } == true)
            target.addQueryParameter("type", "add").addQueryParameter("t", topic).addQueryParameter("track_type", operation)
        } else target.addQueryParameter("selectedtids", old.id).addQueryParameter("tact", operation)
        if (!signedIn()) throw FavoritesFailure(LoadFailure(FailureReason.Forbidden, 0))
        val result = get(target.build().toString())
        if (result is FetchResult.Failed) throw FavoritesFailure(result.failure)
        val updated = find { item -> if (old != null) item.id == old.id else topicId(item.entry.key.url) == topic }
        val confirmed = when (action) {
            is FavoriteChange.Subscribe -> updated?.subscription == action.subscription
            is FavoriteChange.Pin -> updated?.pinned == !action.favorite.pinned
            is FavoriteChange.Remove -> updated == null
        }
        if (!confirmed) throw FavoritesFailure(LoadFailure(FailureReason.Unexpected, 0))
    }

    private suspend fun find(matches: (Favorite) -> Boolean): Favorite? {
        var url: HttpUrl? = favoritesUrl.newBuilder().setQueryParameter("st", "0").build()
        val seen = mutableSetOf<HttpUrl>()
        repeat(80) {
            val next = url ?: return null
            if (!seen.add(next)) throw FavoritesFailure(LoadFailure(FailureReason.Unexpected, 0))
            val page = load(next)
            page.items.firstOrNull(matches)?.let { return it }
            url = page.next ?: return null
        }
        throw FavoritesFailure(LoadFailure(FailureReason.Unexpected, 0))
    }
}

internal class FavoritesFailure(val failure: LoadFailure) : Exception()

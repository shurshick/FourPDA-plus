package io.github.shurshick.fourpdaplus.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "favorites_cache")
internal data class FavoriteSnapshot(@PrimaryKey val owner: String, val data: String)

@Dao
internal interface FavoritesCache {
    @Query("SELECT * FROM favorites_cache WHERE owner = :owner")
    suspend fun get(owner: String): FavoriteSnapshot?

    @Upsert
    suspend fun save(snapshot: FavoriteSnapshot)

    @Query("DELETE FROM favorites_cache WHERE owner = :owner")
    suspend fun clear(owner: String)
}

internal fun favoriteSnapshot(owner: String, options: ListingOptions, page: FavoritesPage): FavoriteSnapshot {
    val entries = JSONArray()
    for (favorite in page.items) {
        val entry = favorite.entry
        entries.put(JSONObject()
            .put("id", favorite.id).put("url", entry.key.url).put("title", entry.title)
            .put("summary", entry.summary).put("metadata", entry.metadata).put("unread", entry.unread)
            .put("forum", favorite.forum?.url).put("new", favorite.firstUnread?.url).put("last", favorite.last?.url)
            .put("pinned", favorite.pinned).put("track", favorite.subscription?.wire))
    }
    val data = JSONObject().put("items", entries).put("next", page.next?.toString()).put("order", options.order.wire)
        .put("filter", options.filter.wire).put("days", options.days).put("ascending", options.ascending)
        .put("unread", options.unreadFirst).put("loadAll", options.loadAll)
    return FavoriteSnapshot(owner, data.toString())
}

internal fun parseFavoriteSnapshot(snapshot: FavoriteSnapshot): Pair<ListingOptions, FavoritesPage> {
    val data = JSONObject(snapshot.data)
    val options = ListingOptions(
        TopicOrder.entries.firstOrNull { it.wire == data.optString("order") } ?: TopicOrder.Latest,
        data.optBoolean("ascending"),
        data.optInt("days", 100),
        TopicFilter.entries.firstOrNull { it.wire == data.optString("filter") } ?: TopicFilter.All,
        data.optBoolean("unread"),
        data.optBoolean("loadAll"),
    )
    val entries = data.getJSONArray("items")
    val items = (0 until entries.length()).mapNotNull { index ->
        val item = entries.getJSONObject(index)
        fun key(field: String) = Site.link(Site.HOME, item.optString(field))?.let(Site::destination)
        val link = key("url") ?: return@mapNotNull null
        Favorite(
            item.getString("id"),
            Entry(link, item.getString("title"), item.optString("summary"), item.optString("metadata"),
                unread = item.optBoolean("unread")),
            key("forum"), key("new"), key("last"), item.optBoolean("pinned"),
            Subscription.entries.firstOrNull { it.wire == item.optString("track") },
        )
    }
    val next = Site.link(Site.HOME, data.optString("next"))?.takeIf {
        it.queryParameter("act") == "fav" && it.encodedPath == forumHome.encodedPath
    }
    return options to FavoritesPage(items, next)
}

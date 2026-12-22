package io.github.shurshick.fourpdaplus.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import java.io.InputStream

internal data class ForumSection(
    val id: String,
    val parent: String?,
    val title: String,
    val description: String,
    val hasTopics: Boolean,
    val iconUrl: String?,
)

internal class ForumCatalog(private val openAsset: () -> InputStream) {
    suspend fun sections(): List<ForumSection> = withContext(Dispatchers.IO) {
        val json = openAsset().bufferedReader().use { JSONArray(it.readText()) }
        List(json.length()) { index ->
            val entry = json.getJSONObject(index)
            ForumSection(
                entry.getString("id"),
                entry.optString("parentId").takeIf { it.isNotBlank() },
                entry.getString("title"),
                if (entry.isNull("description")) "" else entry.optString("description"),
                entry.optBoolean("isHasTopics"),
                forumIconUrl(entry.optString("iconUrl")),
            )
        }
    }
}

internal fun forumIconUrl(value: String): String? {
    val url = value.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty()
    } ?: return null
    if (url.host == "ds-assets.cdn.devapps.ru") {
        val file = url.pathSegments.singleOrNull()?.takeIf(String::isNotBlank) ?: return null
        return requireNotNull(Site.HOME.toHttpUrlOrNull()).newBuilder().addPathSegment("s").addPathSegment(file).build().toString()
    }
    return url.takeIf { Site.allowed(it) }?.toString()
}

package io.github.shurshick.fourpdaplus.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.InputStream

internal data class ForumSection(
    val id: String,
    val parent: String?,
    val title: String,
    val description: String,
    val hasTopics: Boolean,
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
            )
        }
    }
}

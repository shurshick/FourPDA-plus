package io.github.shurshick.fourpdaplus.data

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException

internal const val REPOSITORY_URL = "https://github.com/shurshick/FourPDA-plus"
internal data class ClientRelease(val name: String, val url: String, val notes: String, val sha256: String?, val size: Long)

internal fun versionOrder(name: String): Long? {
    val version = Regex("""(\d{1,5})\.(\d{1,5})\.(\d{1,5})(-dev)?""").matchEntire(name) ?: return null
    val (major, minor, patch, suffix) = version.destructured
    return ((major.toLong() * 100000 + minor.toInt()) * 100000 + patch.toInt()) * 2 +
        if (suffix.isEmpty()) 1 else 0
}

internal fun publishedRelease(releases: JSONArray, allowDev: Boolean): ClientRelease? {
    val found = mutableListOf<ClientRelease>()
    for (i in 0 until releases.length()) {
        val item = releases.optJSONObject(i) ?: continue
        if (item.optBoolean("draft") || (!allowDev && item.optBoolean("prerelease"))) continue
        val version = item.optString("tag_name").removePrefix("v")
        if (versionOrder(version) == null || (!allowDev && version.endsWith("-dev"))) continue
        val assets = item.optJSONArray("assets") ?: continue
        val url = "$REPOSITORY_URL/releases/download/v$version/FourPDA-plus-$version.apk"
        val index = (0 until assets.length()).firstOrNull {
            assets.optJSONObject(it)?.optString("browser_download_url") == url
        } ?: continue
        val asset = assets.getJSONObject(index)
        val digest = asset.optString("digest").takeIf { it.matches(Regex("sha256:[0-9a-f]{64}")) }
        found.add(ClientRelease(version, url, item.optString("body").take(2500),
            digest?.removePrefix("sha256:"), asset.optLong("size")))
    }
    return found.maxByOrNull { requireNotNull(versionOrder(it.name)) }
}

// Explicit checks only. The public GitHub request never uses the forum client.
internal suspend fun checkRelease(allowDev: Boolean): ClientRelease? = suspendCancellableCoroutine { result ->
    val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).followRedirects(false).build()
    val call = client.newCall(Request.Builder()
        .url("https://api.github.com/repos/shurshick/FourPDA-plus/releases?per_page=20")
        .header("Accept", "application/vnd.github+json").build())
    result.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = result.resume(null)
        override fun onResponse(call: Call, response: Response) {
            val release = try {
                response.use {
                    if (!it.isSuccessful || it.body.source().request(1048577)) null
                    else publishedRelease(JSONArray(it.body.string()), allowDev)
                }
            } catch (_: IOException) { null } catch (_: JSONException) { null }
            result.resume(release)
        }
    })
}

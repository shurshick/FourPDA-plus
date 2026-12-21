package io.github.shurshick.fourpdaplus.data

import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun notesServer(value: String): HttpUrl? = value.trim().takeIf { it.length <= 4096 }
    ?.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.fragment == null
    }?.newBuilder()?.removeAllQueryParameters("action")?.removeAllQueryParameters("id")?.build()

internal fun HttpUrl.notesServerKey(): String = digestNote(
    newBuilder().removeAllQueryParameters("password").build().toString(),
)

internal data class ServerNote(val id: Long, val value: LocalNote) {
    val content = value.syncContent()
}

internal class NotesServerException(message: String) : IOException(message)
internal class NotesInsertNotSent(cause: IOException) : IOException(cause)

internal class NotesWire(
    private val endpoint: HttpUrl,
    private val client: OkHttpClient,
) {
    suspend fun get(): List<ServerNote> = request("get")
    suspend fun insert(note: LocalNote): List<ServerNote> = request("ins", note = note)
    suspend fun delete(id: Long): List<ServerNote> = request("del", id = id)

    private suspend fun request(action: String, note: LocalNote? = null, id: Long? = null): List<ServerNote> =
        withContext(Dispatchers.IO) {
            val url = endpoint.newBuilder().setQueryParameter("action", action).apply {
                id?.let { setQueryParameter("id", it.toString()) }
            }.build()
            val body = note?.let { InsertBody(it.wireJson().toString().toByteArray()) }
            val request = Request.Builder().url(url).header("Accept", "application/json")
                .header("Cache-Control", "no-cache, no-store").apply {
                    body?.let(::post)
                }.build()
            try {
                client.newCall(request).readNotes()
            } catch (error: IOException) {
                if (body != null && !body.started) throw NotesInsertNotSent(error)
                throw error
            }
        }
}

internal fun notesHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .followRedirects(false)
    .retryOnConnectionFailure(false)
    .connectTimeout(8, TimeUnit.SECONDS)
    .callTimeout(20, TimeUnit.SECONDS)
    .build()

private const val MAX_BYTES = 16L * 1024 * 1024
private const val MAX_ROWS = 10_000

private class InsertBody(private val bytes: ByteArray) : RequestBody() {
    override fun contentType(): MediaType = "application/json; charset=utf-8".toMediaType()
    override fun contentLength(): Long = bytes.size.toLong()
    override fun isOneShot(): Boolean = true
    @Volatile var started = false
        private set

    override fun writeTo(sink: BufferedSink) {
        started = true
        sink.write(bytes)
    }
}

private suspend fun Call.readNotes(): List<ServerNote> = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { continuation.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) {
            val rows = try {
                response.use {
                    if (!it.isSuccessful) throw NotesServerException("Сервер заметок ответил HTTP ${it.code}")
                    val source = it.body.source()
                    if (source.request(MAX_BYTES + 1)) throw NotesServerException("Ответ сервера превышает 16 МБ")
                    decodeServerNotes(source.readUtf8())
                }
            } catch (error: IOException) {
                continuation.resumeWithException(error)
                return
            }
            continuation.resume(rows)
        }
    })
}

internal fun decodeServerNotes(text: String): List<ServerNote> {
    try {
        val tokener = JSONTokener(text)
        val rows = tokener.nextValue() as? JSONArray ?: throw JSONException("Expected array")
        if (tokener.nextClean() != 0.toChar()) throw JSONException("Trailing content")
        if (rows.length() > MAX_ROWS) throw NotesServerException("На сервере больше 10 000 заметок")
        val ids = HashSet<Long>()
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            val id = row.get("_id").toString().toLongOrNull()
            if (id == null || id <= 0 || !ids.add(id)) throw JSONException("Invalid note ID")
            ServerNote(id, LocalNote(
                title = row.noteField("Title"), body = row.noteField("Body"), source = row.noteField("Url"),
                topicId = row.noteField("TopicId"), postId = row.noteField("PostId"), userId = row.noteField("UserId"),
                user = row.noteField("User"), topic = row.noteField("Topic"), date = row.noteField("Date"),
            ))
        }
    } catch (_: JSONException) {
        throw NotesServerException("Неверный ответ notes.php. Проверь ссылку и пароль")
    }
}

private fun JSONObject.noteField(key: String): String {
    val value = get(key)
    if (value == JSONObject.NULL) return ""
    if (value is String || value is Number) return value.toString()
    throw JSONException("Invalid note field")
}

private fun LocalNote.wireJson() = JSONObject()
    .put("Title", title).put("Body", body).put("Url", source).put("TopicId", topicId).put("PostId", postId)
    .put("UserId", userId).put("User", user).put("Topic", topic).put("Date", date)

internal fun LocalNote.syncContent(): String = digestNote(wireJson().toString())

private fun digestNote(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).toHexString()

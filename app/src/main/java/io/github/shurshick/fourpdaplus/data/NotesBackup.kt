package io.github.shurshick.fourpdaplus.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

internal enum class NotesFileProblem { Invalid, TooLarge }
internal class NotesFileException(val problem: NotesFileProblem) : IOException()

private const val LEGACY_TABLE = "Notes"
private const val MAX_BYTES = 16L * 1024 * 1024
private const val MAX_ROWS = 10_000
private val columns = arrayOf("Title", "Body", "Url", "TopicId", "PostId", "UserId", "User", "Topic", "Date")
private val sqliteSignature = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

internal class NotesBackup(private val context: Context) {
    suspend fun read(uri: Uri): List<LocalNote> = withContext(Dispatchers.IO) {
        temporaryDatabase { file ->
            val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("Missing backup stream")
            stream.use { input -> file.outputStream().use { copyBackup(input, it) } }
            readNotesFile(file)
        }
    }

    suspend fun save(uri: Uri, notes: List<LocalNote>) = withContext(Dispatchers.IO) {
        temporaryDatabase { file ->
            writeNotesFile(file, notes)
            coroutineContext.ensureActive()
            val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Missing backup destination")
            output.use { file.inputStream().use { input -> copyBackup(input, output) } }
        }
    }

    private suspend fun <T> temporaryDatabase(perform: suspend (File) -> T): T {
        val file = File.createTempFile("fourpda-notes-", ".sqlite", context.cacheDir)
        return try { perform(file) } finally { SQLiteDatabase.deleteDatabase(file) }
    }

    private suspend fun copyBackup(input: InputStream, output: OutputStream) {
        var total = 0L
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            coroutineContext.ensureActive()
            val length = input.read(buffer)
            if (length < 0) break
            total += length
            if (total > MAX_BYTES) throw NotesFileException(NotesFileProblem.TooLarge)
            output.write(buffer, 0, length)
        }
    }
}

internal fun readNotesFile(file: File): List<LocalNote> {
    if (file.length() > MAX_BYTES) throw NotesFileException(NotesFileProblem.TooLarge)
    val valid = file.inputStream().buffered().use { stream ->
        sqliteSignature.all { byte -> stream.read() == byte.toInt() }
    }
    if (!valid) throw NotesFileException(NotesFileProblem.Invalid)
    return SQLiteDatabase.openDatabase(file.absolutePath, null,
        SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
        db.execSQL("PRAGMA trusted_schema=OFF")
        val table = db.rawQuery("SELECT sql FROM sqlite_master WHERE type = 'table' AND name = ? COLLATE NOCASE",
            arrayOf(LEGACY_TABLE)).use { if (it.moveToFirst()) it.getString(0) else null }
        if (table?.trimStart()?.startsWith("CREATE TABLE", ignoreCase = true) != true) {
            throw NotesFileException(NotesFileProblem.Invalid)
        }
        val integrity = db.rawQuery("PRAGMA quick_check(1)", null).use { it.moveToFirst() && it.getString(0) == "ok" }
        if (!integrity) throw NotesFileException(NotesFileProblem.Invalid)
        db.query(LEGACY_TABLE, columns, null, null, null, null, "Date DESC, _id DESC", (MAX_ROWS + 1).toString())
            .use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        if (size == MAX_ROWS) throw NotesFileException(NotesFileProblem.TooLarge)
                        val values = columns.indices.map { cursor.getString(it).orEmpty() }
                        add(LocalNote(title = values[0], body = values[1], source = values[2],
                            topicId = values[3], postId = values[4], userId = values[5], user = values[6],
                            topic = values[7], date = values[8]))
                    }
                }
            }
    }
}

internal fun writeNotesFile(file: File, notes: List<LocalNote>) {
    if (notes.size > MAX_ROWS) throw NotesFileException(NotesFileProblem.TooLarge)
    SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
        db.beginTransaction()
        try {
            db.execSQL(
                """
                CREATE TABLE Notes (
                    _id INTEGER PRIMARY KEY AUTOINCREMENT,
                    Title TEXT, Body TEXT, Url TEXT, TopicId TEXT,
                    PostId TEXT, UserId TEXT, User TEXT, Topic TEXT, Date DATE NOT NULL
                )
                """.trimIndent(),
            )
            for (note in notes.asReversed()) db.insertOrThrow(LEGACY_TABLE, null, ContentValues().apply {
                put("Title", note.title)
                put("Body", note.body)
                put("Url", note.source)
                put("TopicId", note.topicId)
                put("PostId", note.postId)
                put("UserId", note.userId)
                put("User", note.user)
                put("Topic", note.topic)
                put("Date", note.date)
            })
            db.version = 1
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    if (file.length() > MAX_BYTES) throw NotesFileException(NotesFileProblem.TooLarge)
}

package io.github.shurshick.fourpdaplus.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class NotesBackupTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun opensTheLegacyLayoutAndExportsACompatibleBackup() {
        val legacy = File.createTempFile("legacy-notes-", ".sqlite", context.cacheDir)
        val exported = File.createTempFile("exported-notes-", ".sqlite", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(legacy, null).use { db ->
                db.execSQL("""CREATE TABLE Notes (_id INTEGER PRIMARY KEY AUTOINCREMENT, Title TEXT, Body TEXT,
                    Url TEXT, TopicId TEXT, PostId TEXT, UserId TEXT, User TEXT, Topic TEXT, Date DATE NOT NULL)""")
                db.execSQL("INSERT INTO Notes VALUES(17,'Совет','Строка 1\nСтрока 2'," +
                    "'http://4pda.ru/forum/index.php?showtopic=55&view=findpost&p=120','55','120','101','Автор'," +
                    "'Обсуждение','2026.01.02 09:10:11')")
            }
            val original = legacy.readBytes()
            val notes = readNotesFile(legacy)
            val note = notes.single()
            assertEquals("120", note.postId)
            assertEquals("101", note.userId)
            assertEquals("Автор", note.user)
            assertEquals("2026.01.02 09:10:11", note.date)
            writeNotesFile(exported, notes)
            assertEquals(notes, readNotesFile(exported))
            assertEquals(original.toList(), legacy.readBytes().toList())
            SQLiteDatabase.openDatabase(exported.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                assertEquals(1, db.version)
                db.rawQuery("PRAGMA integrity_check", null).use {
                    it.moveToFirst()
                    assertEquals("ok", it.getString(0))
                }
            }
        } finally {
            SQLiteDatabase.deleteDatabase(legacy)
            SQLiteDatabase.deleteDatabase(exported)
        }
    }

    @Test
    fun importIsAtomicAndRepeatingItDoesNotDuplicateNotes(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, PublicDatabase::class.java).build()
        try {
            db.notes().insert(LocalNote(title = "Заметка на телефоне"))
            val note = LocalNote(title = "Заметка из копии", topicId = "55", date = "2026.01.02 09:10:11")
            assertEquals(2, db.notes().merge(listOf(note, note)))
            assertEquals(0, db.notes().merge(listOf(note, note)))
            assertEquals(3, db.notes().all().size)
            assertEquals(2, db.notes().observe("55").first().size)
        } finally { db.close() }
    }

    @Test
    fun rejectsAnUnrelatedSqliteDatabase() {
        val unrelated = File.createTempFile("other-notes-", ".sqlite", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(unrelated, null).use {
                it.execSQL("CREATE TABLE unrelated (id INTEGER PRIMARY KEY)")
            }
            assertThrows(NotesFileException::class.java) { readNotesFile(unrelated) }
        } finally { SQLiteDatabase.deleteDatabase(unrelated) }
    }
}

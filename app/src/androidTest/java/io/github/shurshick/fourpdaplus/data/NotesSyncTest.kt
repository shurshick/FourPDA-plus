package io.github.shurshick.fourpdaplus.data

import android.content.Context
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesSyncTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val stamp = "2026.12.21 09:30:00"

    @Test fun mergesBothWaysAcrossRepeatedAndConcurrentRuns() = runBlocking {
        LegacyServer().use { server ->
            val db = Room.inMemoryDatabaseBuilder(context, PublicDatabase::class.java).build()
            try {
                val common = LocalNote(title = "Совпадает", body = "Текст", date = stamp)
                val existing = db.notes().insert(common)
                db.notes().insert(common)
                val onlyLocal = db.notes().insert(LocalNote(title = "Локальная", date = stamp))
                server.seed(common)
                server.seed(LocalNote(title = "С сервера", body = "Заметка по теме", topicId = "1116225", date = stamp))
                val sync = NotesSync(db)
                val first = async { sync.run(server.key, server.wire) }
                val repeat = async { sync.run(server.key, server.wire) }
                assertEquals(NoteSyncResult(1, 2, 0, 0, false), first.await())
                assertEquals(NoteSyncResult(0, 0, 0, 0, false), repeat.await())
                assertEquals(2, server.writes)
                assertEquals(4, server.rows.size)
                assertEquals(2, db.notes().all().count { it.title == common.title })
                assertTrue(db.notes().all().any { it.id == existing && it.body == common.body })
                assertTrue(db.notes().all().any { it.id == onlyLocal && it.title == "Локальная" })
                assertTrue(db.notes().all().any { it.title == "С сервера" && it.topicId == "1116225" })
            } finally { db.close() }
        }
    }

    @Test fun confirmsInsertAfterSocketFailureAndProcessRestartWithoutResending() = runBlocking {
        LegacyServer().use { server ->
            val name = "notes-sync-reopen-test.db"
            context.deleteDatabase(name)
            fun open() = Room.databaseBuilder(context, PublicDatabase::class.java, name).build()
            var db = open()
            try {
                val original = LocalNote(title = "Локальная", body = "Содержимое", date = stamp)
                val id = db.notes().insert(original)
                server.dropReplyAndRead = true
                assertTrue(NotesSync(db).run(server.key, server.wire).pending)
                assertEquals(1, server.writes)
                assertEquals(original.copy(id = id), db.notes().all().single())
                assertNotNull(db.noteSync().pending(server.key))
                db.close()
                db = open()
                assertFalse(NotesSync(db).run(server.key, server.wire).pending)
                assertEquals(NoteSyncResult(0, 0, 0, 0, false), NotesSync(db).run(server.key, server.wire))
                assertEquals(1, server.writes)
                assertEquals(1, server.rows.size)
                assertEquals(original.copy(id = id), db.notes().all().single())
                assertNull(db.noteSync().pending(server.key))
            } finally {
                db.close()
                context.deleteDatabase(name)
            }
        }
    }

    @Test fun editsReplaceTheOldVersionAndDeletesPropagateWithoutRecreatingLocally() = runBlocking {
        LegacyServer().use { server ->
            val db = Room.inMemoryDatabaseBuilder(context, PublicDatabase::class.java).build()
            try {
                val original = LocalNote(title = "Черновик", body = "Текст", date = stamp)
                val remoteId = server.seed(original)
                val sync = NotesSync(db)
                sync.run(server.key, server.wire)
                val originalLocal = db.notes().all().single()
                val edited = originalLocal.copy(title = "Готово", body = "Исправленный текст")
                db.notes().update(edited)
                assertEquals(NoteSyncResult(0, 1, 1, 0, false), sync.run(server.key, server.wire))
                assertEquals(edited, db.notes().all().single())
                assertFalse(server.rows.containsKey(remoteId))
                assertEquals("Готово", server.rows.values.single().getString("Title"))

                db.notes().delete(edited.id)
                assertEquals(NoteSyncResult(0, 0, 1, 0, false), sync.run(server.key, server.wire))
                assertEquals(NoteSyncResult(0, 0, 0, 0, false), sync.run(server.key, server.wire))
                assertTrue(db.notes().all().isEmpty())
                assertTrue(server.rows.isEmpty())
            } finally { db.close() }
        }
    }

    @Test fun badResponseAndServerDeletionPreserveLocalNotes() = runBlocking {
        LegacyServer().use { server ->
            val db = Room.inMemoryDatabaseBuilder(context, PublicDatabase::class.java).build()
            try {
                val retained = LocalNote(title = "Останется на устройстве", date = stamp)
                val remoteId = server.seed(retained)
                val sync = NotesSync(db)
                sync.run(server.key, server.wire)
                val saved = db.notes().all().single()
                server.badResponse = true
                assertTrue(runCatching { sync.run(server.key, server.wire) }.exceptionOrNull() is NotesServerException)
                assertEquals(listOf(saved), db.notes().all())
                server.badResponse = false
                server.rows.remove(remoteId)
                sync.run(server.key, server.wire)
                assertEquals(listOf(saved), db.notes().all())
                assertTrue(server.rows.isEmpty())
                assertEquals(0, server.writes)
            } finally { db.close() }
        }
    }

    @Test fun preservesLocalContentWhenServerReusesANoteId() = runBlocking {
        LegacyServer().use { server ->
            val db = Room.inMemoryDatabaseBuilder(context, PublicDatabase::class.java).build()
            try {
                val id = server.seed(LocalNote(title = "Первая база", body = "Локальная версия", date = stamp))
                val sync = NotesSync(db)
                sync.run(server.key, server.wire)
                val saved = db.notes().all().single()
                server.rows.getValue(id).put("Title", "Другая база").put("Body", "Серверная версия")
                assertEquals(NoteSyncResult(0, 0, 0, 1, false), sync.run(server.key, server.wire))
                assertEquals(NoteSyncResult(0, 0, 0, 1, false), sync.run(server.key, server.wire))
                assertEquals(listOf(saved), db.notes().all())
                assertEquals("Серверная версия", server.rows.getValue(id).getString("Body"))
                assertEquals(0, server.writes)
            } finally { db.close() }
        }
    }

    @Test fun migratesVersionThreeWithAnExistingLocalNote() = runBlocking {
        val name = "notes-sync-v3-test.db"
        context.deleteDatabase(name)
        val expected = LocalNote(id = 19, title = "До обновления", body = "Содержимое", topicId = "1116225", date = stamp)
        val test = InstrumentationRegistry.getInstrumentation().context
        val schemaPath = "io.github.shurshick.fourpdaplus.data.PublicDatabase/3.json"
        val draft = PostDraft("guest", "Reply/33/1116225/", "Прежний текст", "Тема", "Причина")
        val schema = test.assets.open(schemaPath).bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { legacy ->
            val entities = schema.getJSONArray("entities")
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                legacy.execSQL(entity.getString("createSql").replace("${'$'}{TABLE_NAME}", entity.getString("tableName")))
                val indices = entity.optJSONArray("indices") ?: continue
                for (position in 0 until indices.length()) {
                    legacy.execSQL(indices.getJSONObject(position).getString("createSql")
                        .replace("${'$'}{TABLE_NAME}", entity.getString("tableName")))
                }
            }
            legacy.execSQL(
                "INSERT INTO notes (id, title, body, source, topicId, postId, userId, user, topic, date) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any>(expected.id, expected.title, expected.body, "", expected.topicId, "", "", "", "", expected.date),
            )
            legacy.execSQL(
                "INSERT INTO post_drafts (owner, target, body, title, reason) VALUES (?, ?, ?, ?, ?)",
                arrayOf(draft.owner, draft.target, draft.body, draft.title, draft.reason),
            )
            legacy.version = 3
        }
        val db = Room.databaseBuilder(context, PublicDatabase::class.java, name).build()
        try {
            assertEquals(listOf(expected), db.notes().all())
            assertTrue(db.noteSync().links("unused").isEmpty())
            assertEquals(draft, db.drafts().get(draft.owner, draft.target))
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun rejectsInvalidServerAndChecksRecordIdentity() {
        assertNull(notesServer("http://example.test/notes.php?password=test"))
        assertNull(notesServer("https://account@example.test/notes.php"))
        val first = requireNotNull(notesServer("https://example.test/notes.php?password=before&action=del&id=3"))
        val second = requireNotNull(notesServer("https://example.test/notes.php?password=after"))
        assertNull(first.queryParameter("action"))
        assertNull(first.queryParameter("id"))
        assertEquals(first.notesServerKey(), second.notesServerKey())
        assertTrue(runCatching { decodeServerNotes("""[{"_id":2},{"_id":2}]""") }.exceptionOrNull() is NotesServerException)
    }

    private class LegacyServer : AutoCloseable {
        val rows = sortedMapOf<Long, JSONObject>()
        private var last = 0L
        var writes = 0
            private set
        @Volatile var dropReplyAndRead = false
        @Volatile var badResponse = false
        private var rejectNextRead = false
        private val host = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
        private val server = MockWebServer().apply {
            useHttps(HandshakeCertificates.Builder().heldCertificate(host).build().sslSocketFactory())
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = serve(request)
            }
            start()
        }
        private val cert = HandshakeCertificates.Builder().addTrustedCertificate(host.certificate).build()
        private val endpoint = requireNotNull(notesServer(server.url("/notes.php?password=fixture").toString()))
        val key = endpoint.notesServerKey()
        val wire = NotesWire(endpoint, notesHttpClient().newBuilder().sslSocketFactory(cert.sslSocketFactory(), cert.trustManager).build())

        fun seed(note: LocalNote): Long = add(JSONObject().put("Title", note.title).put("Body", note.body)
            .put("Url", note.source).put("TopicId", note.topicId).put("PostId", note.postId).put("UserId", note.userId)
            .put("User", note.user).put("Topic", note.topic).put("Date", note.date))

        @Synchronized private fun add(note: JSONObject): Long = (++last).also { rows[it] = note.put("_id", it) }

        @Synchronized private fun serve(request: RecordedRequest): MockResponse {
            check(request.url.queryParameter("password") == "fixture")
            check(request.headers["Cookie"] == null)
            when (request.url.queryParameter("action")) {
                "get" -> {
                    check(request.method == "GET")
                    if (rejectNextRead) {
                        rejectNextRead = false
                        return MockResponse.Builder().code(503).build()
                    }
                    if (badResponse) return MockResponse(body = "<html>Недоступно</html>")
                }
                "ins" -> {
                    check(request.method == "POST")
                    writes++
                    add(JSONObject(requireNotNull(request.body).utf8()))
                    if (dropReplyAndRead) {
                        dropReplyAndRead = false
                        rejectNextRead = true
                        return MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
                    }
                }
                "del" -> {
                    check(request.method == "GET")
                    rows.remove(requireNotNull(request.url.queryParameter("id")).toLong())
                }
                else -> return MockResponse.Builder().code(400).build()
            }
            return MockResponse.Builder().body(JSONArray(rows.values).toString()).addHeader("Content-Type", "application/json").build()
        }

        override fun close() { server.close() }
    }
}

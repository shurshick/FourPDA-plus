package io.github.shurshick.fourpdaplus.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.withTransaction
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Entity(tableName = "note_sync_links", primaryKeys = ["server", "remoteId"])
internal data class NoteLink(
    val server: String,
    val remoteId: Long,
    val localId: Long?,
    val content: String,
)

@Entity(tableName = "note_sync_inserts", primaryKeys = ["server"])
internal data class NoteInsert(
    val server: String,
    val localId: Long,
    val replaces: Long?,
    val content: String,
    val afterId: Long,
) {
    fun matches(note: ServerNote): Boolean = note.id > afterId && note.content == content
}

@Dao
internal interface NotesSyncDao {
    @Query("SELECT * FROM note_sync_links WHERE server = :server")
    suspend fun links(server: String): List<NoteLink>

    @Upsert
    suspend fun put(link: NoteLink)

    @Query("SELECT * FROM note_sync_inserts WHERE server = :server")
    suspend fun pending(server: String): NoteInsert?

    @Insert
    suspend fun putPending(insert: NoteInsert)

    @Query("DELETE FROM note_sync_inserts WHERE server = :server")
    suspend fun finish(server: String)
}

internal data class NoteSyncResult(
    val downloaded: Int,
    val uploaded: Int,
    val deleted: Int,
    val conflicts: Int,
    val pending: Boolean,
)

internal class NotesSync(private val db: PublicDatabase) {
    private val lock = Mutex()
    private val notes = db.notes()
    private val journal = db.noteSync()

    suspend fun run(server: String, wire: NotesWire): NoteSyncResult = lock.withLock {
        var remote = wire.get()
        var uploaded = confirm(server, remote)
        val downloaded = pull(server, remote)
        if (journal.pending(server) != null) return@withLock NoteSyncResult(downloaded, uploaded, 0, 0, true)

        // Use the baseline taken at pull. An edit during the request stays in Room for the next run.
        val active = journal.links(server).mapNotNull { link -> link.localId?.let { it to link } }.toMap()
        for (note in notes.all().sortedBy(LocalNote::id)) {
            val link = active[note.id]
            val content = note.syncContent()
            if (content == link?.content) continue
            if (link != null && remote.any { it.id == link.remoteId && it.content != link.content }) continue

            val pending = NoteInsert(server, note.id, link?.remoteId, content, remote.maxOfOrNull(ServerNote::id) ?: 0)
            // Commit before sending. An ambiguous insert is checked by GET, never sent twice automatically.
            journal.putPending(pending)
            remote = try {
                wire.insert(note)
            } catch (error: NotesInsertNotSent) {
                journal.finish(server)
                throw error
            } catch (_: IOException) {
                try {
                    wire.get()
                } catch (_: IOException) {
                    return@withLock NoteSyncResult(downloaded, uploaded, 0, 0, true)
                }
            }
            val confirmed = confirm(server, remote)
            if (confirmed == 0) return@withLock NoteSyncResult(downloaded, uploaded, 0, 0, true)
            uploaded += confirmed
        }

        var deleted = 0
        var conflicts = 0
        val local = notes.all().associateBy(LocalNote::id)
        for (link in journal.links(server)) {
            val row = remote.firstOrNull { it.id == link.remoteId } ?: continue
            val note = local[link.localId]
            if (row.content != link.content) {
                conflicts++
            } else if (note == null) {
                remote = wire.delete(row.id)
                if (remote.any { it.id == row.id }) throw NotesServerException("Сервер не подтвердил удаление заметки")
                deleted++
            }
        }
        NoteSyncResult(downloaded + pull(server, remote), uploaded, deleted, conflicts, false)
    }

    private suspend fun confirm(server: String, remote: List<ServerNote>): Int = db.withTransaction {
        val pending = journal.pending(server) ?: return@withTransaction 0
        val links = journal.links(server)
        val linkedIds = links.mapTo(HashSet(), NoteLink::remoteId)
        val row = remote.singleOrNull { it.id !in linkedIds && pending.matches(it) } ?: return@withTransaction 0
        links.firstOrNull { it.remoteId == pending.replaces }?.let { journal.put(it.copy(localId = null)) }
        journal.put(NoteLink(server, row.id, pending.localId, pending.content))
        journal.finish(server)
        1
    }

    private suspend fun pull(server: String, remote: List<ServerNote>): Int = db.withTransaction {
        val links = journal.links(server)
        val pending = journal.pending(server)
        val byRemote = links.associateBy(NoteLink::remoteId)
        val linkedLocal = links.mapNotNullTo(HashSet(), NoteLink::localId)
        val current = notes.all().associateBy(LocalNote::id)
        val available = current.values.filter { it.id !in linkedLocal && it.id != pending?.localId }
            .groupBy(LocalNote::syncContent).mapValues { (_, matches) -> ArrayDeque(matches.sortedBy(LocalNote::id)) }
        var added = 0
        for (row in remote.sortedBy(ServerNote::id)) {
            val link = byRemote[row.id]
            if (link == null) {
                if (pending?.matches(row) == true) continue
                val id = available[row.content]?.removeFirstOrNull()?.id ?: notes.insert(row.value).also { added++ }
                journal.put(NoteLink(server, row.id, id, row.content))
            } else if (link.content != row.content) {
                val note = current[link.localId]
                if (note != null && note.syncContent() == link.content) {
                    notes.update(row.value.copy(id = note.id))
                    journal.put(link.copy(content = row.content))
                }
            }
        }
        added
    }
}

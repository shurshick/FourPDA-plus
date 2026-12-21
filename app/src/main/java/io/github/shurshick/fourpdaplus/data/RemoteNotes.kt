package io.github.shurshick.fourpdaplus.data

import android.content.Context
import java.security.GeneralSecurityException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class RemoteNotes(context: Context, db: PublicDatabase) {
    private val address = PrivateText(context, "fourpda.notes.server")
    private val client = notesHttpClient()
    private val service = NotesSync(db)
    private val lock = Mutex()

    suspend fun host(): String? = withContext(Dispatchers.IO) {
        address.read()?.let(::notesServer)?.host
    }

    suspend fun connect(value: String): String = lock.withLock {
        val endpoint = notesServer(value) ?: throw NotesServerException("Введи полный HTTPS-адрес notes.php")
        NotesWire(endpoint, client).get()
        withContext(Dispatchers.IO) {
            try {
                address.save(endpoint.toString())
            } catch (_: GeneralSecurityException) {
                throw NotesServerException("Не удалось сохранить адрес сервера")
            }
        }
        endpoint.host
    }

    suspend fun disconnect() = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                address.clear()
            } catch (_: GeneralSecurityException) {
                throw NotesServerException("Не удалось отключить сервер")
            }
        }
    }

    suspend fun sync(): NoteSyncResult = lock.withLock {
        val endpoint = withContext(Dispatchers.IO) { address.read()?.let(::notesServer) }
            ?: throw NotesServerException("Сначала подключи сервер заметок")
        withContext(Dispatchers.Default) { service.run(endpoint.notesServerKey(), NotesWire(endpoint, client)) }
    }
}

package io.github.shurshick.fourpdaplus

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import io.github.shurshick.fourpdaplus.ui.AttachmentSession
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import io.github.shurshick.fourpdaplus.data.AttachmentDownloader
import io.github.shurshick.fourpdaplus.data.AccountStore
import io.github.shurshick.fourpdaplus.data.ForumAccount
import io.github.shurshick.fourpdaplus.data.historyMigration
import io.github.shurshick.fourpdaplus.data.ForumAuth
import io.github.shurshick.fourpdaplus.data.ForumAlerts
import io.github.shurshick.fourpdaplus.data.DownloadsStore
import io.github.shurshick.fourpdaplus.data.ForumCatalog
import io.github.shurshick.fourpdaplus.data.SiteHttp
import io.github.shurshick.fourpdaplus.data.pageClient
import io.github.shurshick.fourpdaplus.data.siteConnection
import io.github.shurshick.fourpdaplus.data.FourPdaParser
import io.github.shurshick.fourpdaplus.data.PageRepository
import io.github.shurshick.fourpdaplus.data.NotesBackup
import io.github.shurshick.fourpdaplus.data.PublicDatabase
import io.github.shurshick.fourpdaplus.data.PostDraftStore
import io.github.shurshick.fourpdaplus.data.RemoteNotes

internal val Context.preferences by preferencesDataStore("settings")

class FourPdaApp : Application() {
    private val database by lazy {
        Room.databaseBuilder(this, PublicDatabase::class.java, "public_pages.db")
            .addMigrations(historyMigration).build()
    }
    private val connection by lazy { siteConnection() }
    internal val auth by lazy { ForumAuth(connection, AccountStore(this)) }
    internal val alerts by lazy { ForumAlerts(this) }
    internal val http by lazy { SiteHttp(pageClient(connection)) }
    internal val downloader by lazy { AttachmentDownloader(connection) }
    internal var backgroundDownload by mutableStateOf<AttachmentSession?>(null)
    internal val downloads by lazy { DownloadsStore(contentResolver) }
    internal val history by lazy { database.history() }
    internal val drafts by lazy { PostDraftStore(database.drafts(), contentResolver) }
    internal val favoriteCache by lazy { database.favorites() }
    internal val notes by lazy { database.notes() }
    internal val notesBackup by lazy { NotesBackup(this) }
    internal val remoteNotes by lazy { RemoteNotes(this, database) }
    internal val pages by lazy { PageRepository(database.pages(), http, history = history) }
    internal fun forumPages(account: ForumAccount) = PageRepository(
        database.pages(), SiteHttp(pageClient(account.http)), FourPdaParser(account.id), persist = false, history = history, owner = account.id,
        authorized = { auth.account.value?.http == account.http && account.cookies.memberId() == account.id },
    )
    internal val catalog by lazy { ForumCatalog { assets.open("forum_catalog.json") } }
}

package io.github.shurshick.fourpdaplus

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import io.github.shurshick.fourpdaplus.data.AttachmentDownloader
import io.github.shurshick.fourpdaplus.data.AccountStore
import io.github.shurshick.fourpdaplus.data.ForumAuth
import io.github.shurshick.fourpdaplus.data.DownloadsStore
import io.github.shurshick.fourpdaplus.data.ForumCatalog
import io.github.shurshick.fourpdaplus.data.SiteHttp
import io.github.shurshick.fourpdaplus.data.pageClient
import io.github.shurshick.fourpdaplus.data.siteConnection
import io.github.shurshick.fourpdaplus.data.PageRepository
import io.github.shurshick.fourpdaplus.data.PublicDatabase

internal val Context.preferences by preferencesDataStore("settings")

class FourPdaApp : Application() {
    private val database by lazy {
        Room.databaseBuilder(this, PublicDatabase::class.java, "public_pages.db").build()
    }
    private val connection by lazy { siteConnection() }
    internal val auth by lazy { ForumAuth(connection, AccountStore(this)) }
    internal val http by lazy { SiteHttp(pageClient(connection)) }
    internal val downloader by lazy { AttachmentDownloader(connection) }
    internal val downloads by lazy { DownloadsStore(contentResolver) }
    internal val pages by lazy { PageRepository(database.pages(), http) }
    internal val catalog by lazy { ForumCatalog { assets.open("forum_catalog.json") } }
}

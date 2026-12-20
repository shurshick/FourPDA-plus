package io.github.shurshick.fourpdaplus

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import io.github.shurshick.fourpdaplus.data.ForumCatalog
import io.github.shurshick.fourpdaplus.data.PageRepository
import io.github.shurshick.fourpdaplus.data.PublicDatabase

internal val Context.preferences by preferencesDataStore("settings")

class FourPdaApp : Application() {
    private val database by lazy {
        Room.databaseBuilder(this, PublicDatabase::class.java, "public_pages.db").build()
    }
    internal val pages by lazy { PageRepository(database.pages()) }
    internal val catalog by lazy { ForumCatalog { assets.open("forum_catalog.json") } }
}

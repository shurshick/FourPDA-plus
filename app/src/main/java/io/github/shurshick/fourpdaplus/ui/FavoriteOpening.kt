package io.github.shurshick.fourpdaplus.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.shurshick.fourpdaplus.data.Favorite
import io.github.shurshick.fourpdaplus.data.PageKey
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

internal enum class FavoriteOpening(val label: String) {
    Resume("Продолжить чтение"),
    Unread("К первому непрочитанному"),
    First("К первому сообщению"),
    Last("К последнему сообщению"),
    ;

    fun destination(favorite: Favorite, saved: PageKey?): PageKey = when (this) {
        Resume -> saved ?: favorite.firstUnread ?: favorite.entry.key
        Unread -> favorite.firstUnread ?: favorite.entry.key
        First -> favorite.entry.key
        Last -> favorite.last ?: favorite.entry.key
    }
}

private val favoriteOpening = stringPreferencesKey("favorite_opening")

internal fun DataStore<Preferences>.favoriteOpening() = data
    .map { preferences -> FavoriteOpening.entries.firstOrNull { it.name == preferences[favoriteOpening] } ?: FavoriteOpening.Resume }
    .catch { error -> if (error is IOException) emit(FavoriteOpening.Resume) else throw error }

internal suspend fun DataStore<Preferences>.writeFavoriteOpening(choice: FavoriteOpening) {
    edit { it[favoriteOpening] = choice.name }
}

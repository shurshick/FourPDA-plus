package io.github.shurshick.fourpdaplus.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

internal enum class AlertSource(val title: String, val detail: String, val id: Int) {
    Qms("QMS", "Новые личные сообщения", 4101),
    Mentions("Упоминания", "Новые упоминания на форуме", 4102),
    Favorites("Избранное", "Новые сообщения в сохранённых темах", 4103),
}

internal data class AlertSettings(
    val enabled: Boolean = false,
    val sources: Set<AlertSource> = AlertSource.entries.toSet(),
    val interval: Int = 30,
    val quiet: Boolean = false,
    val quietStart: Int = 22 * 60,
    val quietEnd: Int = 8 * 60,
    val pinnedOnly: Boolean = false,
) {
    val scheduled get() = enabled && sources.isNotEmpty()

    fun quietAt(minute: Int): Boolean = quiet && when {
        quietStart == quietEnd -> false
        quietStart < quietEnd -> minute in quietStart until quietEnd
        else -> minute >= quietStart || minute < quietEnd
    }
}

internal val alertIntervals = listOf(15, 30, 60, 120)
private val enabled = booleanPreferencesKey("alerts_enabled")
private val sources = intPreferencesKey("alerts_sources")
private val interval = intPreferencesKey("alerts_interval")
private val quiet = booleanPreferencesKey("alerts_quiet")
private val start = intPreferencesKey("alerts_quiet_start")
private val end = intPreferencesKey("alerts_quiet_end")
private val pinned = booleanPreferencesKey("alerts_pinned_only")
internal val alertOwner = stringPreferencesKey("alerts_owner")
internal val alertTime = longPreferencesKey("alerts_last_check")
internal val alertFailures = intPreferencesKey("alerts_failed_sources")

internal fun Preferences.alertSettings(): AlertSettings {
    val savedSources = this[sources]
    return AlertSettings(
        enabled = this[enabled] == true,
        sources = AlertSource.entries.filter { savedSources == null || (savedSources and (1 shl it.ordinal)) != 0 }.toSet(),
        interval = this[interval]?.takeIf { it in alertIntervals } ?: 30,
        quiet = this[quiet] == true,
        quietStart = this[start]?.takeIf { it in 0..1439 } ?: 22 * 60,
        quietEnd = this[end]?.takeIf { it in 0..1439 } ?: 8 * 60,
        pinnedOnly = this[pinned] == true,
    )
}

internal fun DataStore<Preferences>.observeAlertSettings(): Flow<AlertSettings> =
    data.map(Preferences::alertSettings).catch { if (it is IOException) emit(AlertSettings()) else throw it }

internal suspend fun DataStore<Preferences>.updateAlerts(change: (AlertSettings) -> AlertSettings): AlertSettings {
    val data = edit { previous ->
        val old = previous.alertSettings()
        val next = change(old)
        previous[enabled] = next.enabled
        previous[sources] = next.sources.fold(0) { mask, source -> mask or (1 shl source.ordinal) }
        previous[interval] = next.interval
        previous[quiet] = next.quiet
        previous[start] = next.quietStart
        previous[end] = next.quietEnd
        previous[pinned] = next.pinnedOnly
        AlertSource.entries.filter { (it in old.sources) != (it in next.sources) ||
            (it == AlertSource.Favorites && old.pinnedOnly != next.pinnedOnly) || !next.enabled }
            .forEach { previous.remove(it.snapshotKey()) }
    }
    return data.alertSettings()
}

internal fun AlertSource.snapshotKey() = stringPreferencesKey("alerts_snapshot_$name")

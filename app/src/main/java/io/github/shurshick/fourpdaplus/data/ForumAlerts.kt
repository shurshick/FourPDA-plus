package io.github.shurshick.fourpdaplus.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.net.toUri
import android.os.Build
import androidx.datastore.preferences.core.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.shurshick.fourpdaplus.FourPdaApp
import io.github.shurshick.fourpdaplus.MainActivity
import io.github.shurshick.fourpdaplus.R
import io.github.shurshick.fourpdaplus.preferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.TimeUnit

private const val PERIODIC_ALERTS = "fourpda-forum-alerts"

internal data class AlertEvent(val cursor: String, val target: PageKey)

internal fun newAlertEvents(source: AlertSource, known: Map<String, String>?, current: Map<String, AlertEvent>): List<AlertEvent> {
    if (known == null) return emptyList()
    return current.filter { (key, item) ->
        val previous = known[key]
        if (source == AlertSource.Favorites) item.cursor != previous
        else (item.cursor.toIntOrNull() ?: 0) > (previous?.toIntOrNull() ?: 0)
    }.values.toList()
}

internal fun nextAlertSnapshot(
    source: AlertSource,
    known: Map<String, String>?,
    current: Map<String, AlertEvent>,
    quiet: Boolean,
): Map<String, String> {
    if (!quiet || known == null) return current.mapValues { it.value.cursor }
    return known.filterKeys(current::containsKey).mapValues { (key, previous) ->
        val now = current.getValue(key).cursor
        if (source != AlertSource.Favorites && (now.toIntOrNull() ?: 0) < (previous.toIntOrNull() ?: 0)) now else previous
    }
}

internal class ForumAlerts(private val app: FourPdaApp) {
    private val lock = Mutex()
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    val settings = app.preferences.observeAlertSettings()

    suspend fun apply(change: (AlertSettings) -> AlertSettings) = lock.withLock {
        val settings = app.preferences.updateAlerts(change)
        val work = WorkManager.getInstance(app)
        if (!settings.scheduled) work.cancelUniqueWork(PERIODIC_ALERTS)
        else {
            val request = PeriodicWorkRequestBuilder<ForumAlertsWorker>(settings.interval.toLong(), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(2, TimeUnit.SECONDS)
                .build()
            work.enqueueUniquePeriodicWork(PERIODIC_ALERTS, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
        for (source in AlertSource.entries) if (!settings.enabled || source !in settings.sources) manager.cancel(source.id)
    }

    fun clearNotifications() {
        AlertSource.entries.forEach { manager.cancel(it.id) }
    }

    fun channels() {
        if (Build.VERSION.SDK_INT >= 26) {
            AlertSource.entries.forEach { source ->
                val channel = NotificationChannel(channelId(source), source.title, NotificationManager.IMPORTANCE_DEFAULT)
                channel.description = source.detail
                channel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                manager.createNotificationChannel(channel)
            }
        }
    }

    suspend fun check(): Int? = lock.withLock {
        app.auth.restore()
        val account = app.auth.account.value?.takeIf { it.cookies.memberId() == it.id } ?: return@withLock null
        val preferences = app.preferences.data.first()
        val plan = preferences.alertSettings()
        if (!plan.scheduled) return@withLock null
        val sameOwner = preferences[alertOwner] == account.id
        val canNotify = app.canPostForumAlerts()
        val clock = Calendar.getInstance()
        val quiet = plan.quietAt(clock.get(Calendar.HOUR_OF_DAY) * 60 + clock.get(Calendar.MINUTE))
        val http = SiteHttp(pageClient(account.http))
        val results = coroutineScope {
            plan.sources.map { source -> async {
                source to withTimeoutOrNull(35_000) { events(source, http, account, plan.pinnedOnly) }
            } }.awaitAll()
        }
        if (app.auth.account.value !== account || account.cookies.memberId() != account.id) return@withLock null
        val deliveries = mutableMapOf<AlertSource, List<AlertEvent>>()
        val clear = mutableSetOf<AlertSource>()
        val captures = results.mapNotNull { (source, events) ->
            events ?: return@mapNotNull null
            val known = if (sameOwner) preferences[source.snapshotKey()]?.let(::readSnapshot) else null
            val changes = newAlertEvents(source, known, events)
            val defer = quiet || !canNotify
            if (events.isEmpty()) clear.add(source)
            if (!defer && changes.isNotEmpty()) deliveries[source] = changes
            source to nextAlertSnapshot(source, known, events, defer)
        }
        val errors = results.size - captures.size
        app.preferences.edit { values ->
            if (!sameOwner) AlertSource.entries.forEach { values.remove(it.snapshotKey()) }
            values[alertOwner] = account.id
            values[alertTime] = System.currentTimeMillis()
            values[alertFailures] = errors
            for ((source, state) in captures) values[source.snapshotKey()] = JSONObject(state).toString()
        }
        if (app.auth.account.value === account && account.cookies.memberId() == account.id) {
            for (source in clear) manager.cancel(source.id)
            for ((source, events) in deliveries) post(source, events)
        }
        errors
    }

    private suspend fun events(
        source: AlertSource, http: SiteHttp, account: ForumAccount, pinnedOnly: Boolean,
    ): Map<String, AlertEvent>? = when (source) {
        AlertSource.Qms -> {
            val key = qmsPage()
            val doc = document(http, key.url)
            withContext(Dispatchers.Default) {
                (doc?.let(::parseQms) as? Page.Listing)?.entries
                    ?.filter { it.unreadCount > 0 }?.associate { it.key.url to AlertEvent(it.unreadCount.toString(), it.key) }
            }
        }
        AlertSource.Mentions -> {
            val doc = document(http, forumHome.toString())
            val count = withContext(Dispatchers.Default) { doc?.let(::unreadMentions) }
            when {
                count == null -> null
                count == 0 -> emptyMap()
                else -> mapOf("mentions" to AlertEvent(count.toString(), Site.mentions))
            }
        }
        AlertSource.Favorites -> favoriteEvents(http, account, pinnedOnly)
    }

    private suspend fun favoriteEvents(http: SiteHttp, account: ForumAccount, pinnedOnly: Boolean): Map<String, AlertEvent>? {
        val repository = FavoritesRepository({ http.get(it) }, { account.cookies.memberId() == account.id })
        var next = favoritesUrl
        val seen = mutableSetOf<String>()
        val events = mutableMapOf<String, AlertEvent>()
        return try {
            repeat(30) {
                if (!seen.add(next.toString())) return null
                val page = repository.load(next)
                for (favorite in page.items) {
                    val target = favorite.firstUnread ?: continue
                    if (pinnedOnly && !favorite.pinned) continue
                    val cursor = favorite.last?.let { postTarget(it.url) } ?: "unread"
                    events[favorite.id] = AlertEvent(cursor, target)
                }
                next = page.next ?: return events
            }
            null
        } catch (_: FavoritesFailure) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    internal fun post(source: AlertSource, events: List<AlertEvent>) {
        channels()
        val destination = events.singleOrNull()?.target ?: when (source) {
            AlertSource.Qms -> qmsPage()
            AlertSource.Mentions -> Site.mentions
            AlertSource.Favorites -> PageKey(PageKind.Favorites, favoritesUrl.toString())
        }
        val intent = Intent(Intent.ACTION_VIEW, destination.url.toUri(), app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(app, source.id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(app, channelId(source))
            else @Suppress("DEPRECATION") (Notification.Builder(app).setDefaults(Notification.DEFAULT_ALL))
        notification.setSmallIcon(R.drawable.ic_notify).setContentTitle(source.title).setContentText(source.detail)
            .setContentIntent(open).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(false)
        try { manager.notify(source.id, notification.build()) } catch (_: SecurityException) { }
    }
}

private suspend fun document(http: SiteHttp, url: String): Document? {
    val page = (http.get(url) as? FetchResult.Ok)?.page ?: return null
    return withContext(Dispatchers.Default) { Jsoup.parse(page.html, page.url) }
}

internal fun unreadMentions(doc: Document): Int? {
    if (doc.selectFirst("form#auth, .errorwrap") != null) return null
    val link = doc.select("a[href*=mentions]").firstOrNull {
        Site.link(doc.location(), it.attr("href"))?.queryParameter("act") == "mentions"
    } ?: return null
    return if (link.hasAttr("data-count")) link.attr("data-count").toIntOrNull()?.coerceAtLeast(0) else 0
}

private fun readSnapshot(raw: String): Map<String, String>? = try {
    val json = JSONObject(raw)
    json.keys().asSequence().associateWith(json::getString)
} catch (_: JSONException) { null }

private fun channelId(source: AlertSource) = "forum_${source.name.lowercase()}"

internal fun Context.canPostForumAlerts(): Boolean =
    (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        getSystemService(NotificationManager::class.java).areNotificationsEnabled()

class ForumAlertsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        (applicationContext as FourPdaApp).alerts.check()
        Result.success()
    } catch (_: IOException) {
        Result.retry()
    }
}

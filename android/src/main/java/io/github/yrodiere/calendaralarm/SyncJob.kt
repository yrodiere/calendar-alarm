package io.github.yrodiere.calendaralarm

import android.Manifest
import android.app.job.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.provider.CalendarContract
import android.util.Log
import io.rebble.pebblekit2.PebbleKitProviderContract
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import io.rebble.pebblekit2.common.model.WatchIdentifier
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.Future

class SyncJob : JobService() {
    companion object {
        private const val CHANGES = 1
        internal const val OFFLINE_LIMIT = 24
        private const val PERIODIC = 2
        private const val NOW = 3
        private const val DUE = 5
        private const val CHECK_VERSION = 6
        private val executor = Executors.newSingleThreadExecutor()

        private val Context.scheduler get() = requireNotNull(getSystemService(JobScheduler::class.java))
        private fun job(c: Context, id: Int) = JobInfo.Builder(id, ComponentName(c, SyncJob::class.java))

        private val connectedWatches = PebbleKitProviderContract.ConnectedWatch.getContentUri("coredevices.coreapp")

        private fun observe(c: Context) {
            val trigger = JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI,
                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS)
            c.scheduler.schedule(job(c, CHANGES).addTriggerContentUri(trigger)
                .addTriggerContentUri(JobInfo.TriggerContentUri(connectedWatches, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(Duration.ofSeconds(1).toMillis())
                .setTriggerContentMaxDelay(Duration.ofSeconds(3).toMillis()).build())
        }

        fun enable(c: Context) {
            if (c.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return
            if (c.scheduler.getPendingJob(CHANGES)?.triggerContentUris?.none { it.uri == connectedWatches } != false) observe(c)
            if (c.scheduler.getPendingJob(PERIODIC) == null)
                c.scheduler.schedule(job(c, PERIODIC).setPeriodic(Duration.ofMinutes(15).toMillis()).setPersisted(true).build())
            request(c)
        }

        fun request(c: Context, resend: Boolean = false) {
            val extras = PersistableBundle().apply { putBoolean("resend", resend) }
            c.scheduler.schedule(job(c, NOW).setExtras(extras).setOverrideDeadline(0).build())
        }

        fun checkVersion(c: Context) {
            c.scheduler.schedule(job(c, CHECK_VERSION).setOverrideDeadline(0).build())
        }

        fun deadline(c: Context, at: Long) {
            val signal = JobWorkItem(Intent().putExtra(DeadlineReceiver.DEADLINE, at))
            if (c.scheduler.enqueue(job(c, DUE).setExpedited(true).build(), signal) != JobScheduler.RESULT_SUCCESS)
                c.scheduler.enqueue(job(c, DUE).setOverrideDeadline(0).build(), signal)
        }
    }

    private val running = mutableMapOf<JobParameters, Future<*>>()

    private fun status(message: String?, key: String = "message") {
        getSharedPreferences("status", 0).edit().putString(key, message).apply()
    }

    override fun onStartJob(params: JobParameters): Boolean {
        running[params] = executor.submit {
            var retry = false
            try {
                if (params.triggeredContentUris?.any { it.authority == connectedWatches.authority } == true)
                    getSharedPreferences("status", 0).edit().remove("verifiedWatch").apply()
                if (params.jobId == DUE) {
                    var signal = params.dequeueWork()
                    while (signal != null) {
                        val firing = signal.intent.getLongExtra(DeadlineReceiver.DEADLINE, 0)
                        synchronize(false, firing)
                        params.completeWork(signal)
                        signal = params.dequeueWork()
                    }
                } else if (params.jobId == CHECK_VERSION) {
                    checkWatchVersion()
                } else synchronize(params.extras.getBoolean("resend"))
            } catch (stopped: InterruptedException) {
                Thread.currentThread().interrupt()
                return@submit
            } catch (failure: Exception) {
                retry = true
                status(failure.message)
                Log.w("EventAlarm", "Sync pending", failure)
            }
            Handler(Looper.getMainLooper()).post {
                if (running.remove(params) == null) return@post
                if (params.jobId == CHANGES) {
                    observe(this)
                    if (retry) request(this)
                }
                jobFinished(params, retry && params.jobId in setOf(NOW, DUE))
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params)?.cancel(true)
        return true
    }

    private fun SharedPreferences.Editor.store() {
        check(commit()) { "Could not save sync progress" }
    }

    private fun connectedWatchId(): String? {
        val id = PebbleKitProviderContract.ConnectedWatch.ID
        return contentResolver.query(connectedWatches, arrayOf(id), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(id)) else null
        }
    }

    private fun checkWatchVersion() {
        val watch = connectedWatchId() ?: return
        WatchLink(this, listOf(WatchIdentifier(watch))).use { link ->
            link.open(allowLaunch = true)
            // An acknowledged handshake without a version identifies a legacy watchapp.
            status(link.releaseVersion.orEmpty(), "watchRelease")
            link.apply(mapOf(WatchProtocol.FINISH to WatchLink.number(1)))
        }
    }

    private fun synchronize(resend: Boolean, firing: Long = 0) {
        val now = Instant.now().epochSecond
        val calendarAccess = checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        val reader = CalendarReader(this)
        val desired = if (calendarAccess)
            reader.read(now, firing) else emptyMap()
        val delivered = getSharedPreferences("delivered", 0)
        // Keep ring history even if filters change or a zero catch-up window stops
        // returning the row between the exact alarm and a second provider signal.
        val historyCutoff = now - Duration.ofDays(7).seconds
        val expired = delivered.all.keys.filter { it.substringAfterLast(':').toLong() < historyCutoff }
        if (expired.isNotEmpty()) delivered.edit().apply { expired.forEach { remove(it) } }.store()
        val byDeadline = desired.entries.sortedBy { it.key.substringAfter(':').toLong() }
        val (elapsed, upcoming) = byDeadline.partition { it.key.substringAfter(':').toLong() <= now }
        val nextDeadline = upcoming.firstOrNull()?.key?.substringAfter(':')?.toLong()
        DeadlineReceiver.schedule(this, nextDeadline)
        val state = getSharedPreferences("status", 0)
        val snapshot = JSONArray()
        upcoming.forEach {
            val row = JSONObject(it.value)
            row.put("sourceCalendar", reader.calendarByOccurrence[row.getLong("id")])
            snapshot.put(row)
        }
        state.edit().putString("upcoming", snapshot.toString()).putLong("phoneDeadline", nextDeadline ?: 0L).apply()
        val watchId = connectedWatchId()
        state.edit().apply {
            if (watchId == null || state.getString("currentWatch", null) != watchId) remove("verifiedWatch")
            if (watchId != null) putString("currentWatch", watchId)
        }.apply()
        if (watchId == null) {
            status("Watch disconnected")
            return
        }
        val inventory = WatchInventory(this, watchId)
        val known = inventory.records
        val legacy = getSharedPreferences("watch", 0)

        fun canLaunch(key: String) = DeliveryOrder.canLaunch(
            cached = WatchInventory.previouslyConfirmed(known.getString(key, null) ?: legacy.getString(key, null)),
            live = key.substringAfter(':').toLong() == firing
        )
        val settings = getSharedPreferences("settings", 0)
        val config = alarmConfiguration(settings)
        val intervals = config.values.joinToString(":")
        val cache = upcoming.take(OFFLINE_LIMIT)
        val retained = (elapsed + cache).map { it.key }.toSet()
        status("${desired.size} calendar reminders · connecting to watch")
        WatchLink(this, listOf(WatchIdentifier(watchId))).use { link ->
            val launchable = elapsed.filter { !delivered.contains(it.key) && canLaunch(it.key) }
            state.edit().remove("verifiedWatch").apply()
            val correctCache = calendarAccess && WatchInventory.needsForegroundSync(known.all, desired, now)
            if (!link.open(allowLaunch = resend || launchable.isNotEmpty() || correctCache)) {
                status("Offline copies refresh when Calendar Alarm opens")
                return
            }
            state.edit().putString("verifiedWatch", watchId.takeIf { link.installation != null }).apply()
            val previousConfig = known.getString("config", "").orEmpty()
            val obsolete = (known.all.keys + legacy.all.keys).filter(WatchInventory::isReminderKey).toSet() - retained
            val due = elapsed.filter { !delivered.contains(it.key) && canLaunch(it.key) }
            fun cancel(key: String) {
                val (id, deadline) = key.split(':')
                val row = JSONObject().put("id", id.toLong()).put("due", deadline.toLong())
                val pending = WatchInventory.pendingWrite(known.getString(key, null), desired[key], null)
                known.edit().putString(key, pending).store()
                link.apply(WatchLink.reminder(row, true))
                known.edit().remove(key).remove("confirmed.$key").remove("failed.$key").store()
            }
            DeliveryOrder.send(resend || link.installation == null || intervals != previousConfig, obsolete, due,
                configure = {
                    link.apply(config.mapValues { WatchLink.number(it.value.toLong()) })
                    known.edit().putString("config", intervals).store()
                },
                cancel = ::cancel,
                ring = { (key, row) ->
                    if (!known.contains(key)) known.edit().putString(key, "ring-pending").store()
                    link.apply(WatchLink.reminder(JSONObject(row), false) + (WatchProtocol.RING_NOW to WatchLink.number(1)))
                    known.edit().putString(key, row).store()
                    delivered.edit().putBoolean(key, true).store()
                })
            val admitted = cache.take(link.cacheCapacity)
            for ((key, _) in cache.drop(admitted.size)) {
                if (known.contains(key)) cancel(key)
            }
            for ((key, row) in admitted) {
                if (!resend && link.installation != null && row == known.getString(key, null)
                    && known.contains("confirmed.$key") && !known.contains("failed.$key")) continue
                inventory.sendReminder(key, row) {
                    link.apply(WatchLink.reminder(JSONObject(row), false) + (WatchProtocol.OFFLINE_CACHE to WatchLink.number(1)))
                }
            }
            legacy.edit().clear().store()
            link.apply(buildMap {
                put(WatchProtocol.FINISH, WatchLink.number(1))
                if (link.supportsAgenda) put(WatchProtocol.AGENDA,
                    PebbleDictionaryItem.Bytes(Agenda.encode(reader.agenda.values, now)))
            })
            status("${admitted.size} upcoming reminders · watch confirmed")
        }
    }
}

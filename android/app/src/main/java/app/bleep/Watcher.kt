// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.bleep.data.Home
import app.bleep.data.Reach
import app.bleep.data.Row
import app.bleep.ui.askTitle
import app.bleep.ui.doing
import app.bleep.ui.wishOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/**
 * Notifications without anybody's servers: while something runs, the phone itself stays connected to the
 * computer and shows one quiet line. When nothing runs any more it lets go.
 */
class Notes(private val hub: Hub) {
    private val app = hub.app
    private val manager = app.getSystemService(NotificationManager::class.java)
    private var before: Map<String, Row> = emptyMap()
    private val asked = HashSet<String>()
    private val seen = HashSet<String>()

    init {
        manager.createNotificationChannel(NotificationChannel(WORK, "Work going on", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        manager.createNotificationChannel(NotificationChannel(ASK, "Needs you", NotificationManager.IMPORTANCE_HIGH))
        manager.createNotificationChannel(NotificationChannel(DONE, "Answers that are done", NotificationManager.IMPORTANCE_DEFAULT))
    }

    /** Called with every change of the list, and when the app is opened or left. */
    fun look(home: Home, front: Boolean) {
        val now = home.threads.associateBy { it.id }
        val set = hub.settings.value
        for (row in home.threads) {
            val ask = row.ask
            if (ask != null && !front && set.tellAsk && asked.add(ask.id)) askFor(row, home, quiet = ask.id in seen)
            if (ask != null && front) seen.add(ask.id)
            if (ask == null) before[row.id]?.ask?.let { gone -> manager.cancel(gone.id, ASK_ID); asked.remove(gone.id); seen.remove(gone.id) }
            val was = before[row.id]
            // Whoever stopped an answer knows that it ended.
            if (was?.run != null && row.run == null && !row.stopped) {
                hub.answered(row.id)
                if (!front && set.tellDone) done(row)
            }
        }
        if (front) {
            manager.activeNotifications.filter { it.notification.channelId != WORK }.forEach { manager.cancel(it.tag, it.id) }
            asked.clear()
        }
        before = now
    }

    private fun open(row: Row): PendingIntent = PendingIntent.getActivity(
        app, row.id.hashCode(),
        Intent(app, MainActivity::class.java).setAction("open-${row.id}").putExtra(MainActivity.OPEN, row.id).putExtra(MainActivity.CODE, row.code),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun press(what: String, id: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
        app, code, Intent(app, Pressed::class.java).setAction(what).putExtra(Pressed.ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun base(channel: String, row: Row) = NotificationCompat.Builder(app, channel).setSmallIcon(R.drawable.sign).setColor(app.getColor(R.color.logo))
        .setContentTitle(row.title).setContentIntent(open(row)).setAutoCancel(true)

    /**
     * Deny can always be pressed. Allow is only offered when the whole command fits in sight, for a phone
     * that may answer, and the phone has to be unlocked for it. A question that was already seen in the
     * app lies there without a sound.
     */
    private fun askFor(row: Row, home: Home, quiet: Boolean) {
        val ask = row.ask ?: return
        val remote = hub.remote.value ?: return
        if (shut) {
            val note = base(ASK, row).setSilent(quiet).setContentTitle("Bleep needs your answer")
                .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH)
            runCatching { manager.notify(ask.id, ASK_ID, note.build()) }
            return
        }
        val wish = wishOf(ask.tool, ask.args, ask.paths)
        val short = !ask.cut && ask.paths == null && '\n' !in wish.text && wish.text.length <= 60 && wish.dangers.isEmpty()
        val lines = listOf(wish.text) + wish.dangers
        val note = base(ASK, row).setSilent(quiet).setSubText(home.projects.firstOrNull { it.id == row.project }?.name)
            .setContentText(if (ask.tool == "edit_file") askTitle(ask) else "${askTitle(ask)}: ${wish.text.lineSequence().first()}")
            .setStyle(NotificationCompat.BigTextStyle().bigText("${askTitle(ask)}\n${lines.joinToString("\n").take(700)}"))
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH)
            // What it is about stays private on a locked phone.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden(ASK, "Bleep needs your answer"))
        if (remote.mayWrite) {
            note.addAction(NotificationCompat.Action.Builder(null, "Deny", press(Pressed.DENY, ask.id, ask.id.hashCode())).build())
            if (short) note.addAction(NotificationCompat.Action.Builder(null, "Allow", press(Pressed.ALLOW, ask.id, ask.id.hashCode() + 1)).setAuthenticationRequired(true).build())
            else note.addAction(NotificationCompat.Action.Builder(null, "Review", open(row)).build())
        }
        runCatching { manager.notify(ask.id, ASK_ID, note.build()) }
    }

    /** What a locked phone shows when its owner hides private content. */
    private fun hidden(channel: String, words: String): Notification =
        NotificationCompat.Builder(app, channel).setSmallIcon(R.drawable.sign).setColor(app.getColor(R.color.logo)).setContentTitle(words).build()

    /** Whoever locks the app does not want its chats read from the notifications either. */
    private val shut get() = hub.settings.value.lock

    private fun done(row: Row) {
        if (shut) {
            val note = base(DONE, row).setContentTitle(if (row.state == Row.FAILED) "An answer failed" else "An answer is done")
            runCatching { manager.notify(row.id, DONE_ID, note.build()) }
            return
        }
        val note = base(DONE, row).setContentText(if (row.state == Row.FAILED) "This answer failed" else row.line.trim().ifBlank { "The answer is done" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (row.state == Row.FAILED) "This answer failed" else row.line.trim()))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden(DONE, if (row.state == Row.FAILED) "An answer failed" else "An answer is done"))
        runCatching { manager.notify(row.id, DONE_ID, note.build()) }
    }

    /** The one line that stays while something runs. It is updated and never makes a sound again. */
    fun working(home: Home, reach: Reach): Notification {
        val rows = home.threads.filter { it.run != null }
        val first = rows.firstOrNull()
        val builder = NotificationCompat.Builder(app, WORK).setSmallIcon(R.drawable.sign).setColor(app.getColor(R.color.logo)).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        if (first == null) return builder.setContentTitle(if (reach == Reach.AWAY) "Waiting for your computer" else "Connected to your computer").setContentIntent(
            PendingIntent.getActivity(app, 1, Intent(app, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
        ).build()
        if (shut) builder.setContentTitle(if (rows.all { it.ask != null }) "Bleep waits for you" else "Bleep is working")
        else builder.setContentTitle(if (rows.size > 1) "${first.title} and ${rows.size - 1} more" else first.title).setContentText(if (first.ask != null) "Waits for your answer" else doing(first))
        builder.setContentIntent(open(first))
        // Nothing moves while everything waits for the person.
        if (rows.any { it.ask == null }) builder.setProgress(0, 0, true)
        if (rows.size == 1 && hub.remote.value?.mayWrite == true) builder.addAction(NotificationCompat.Action.Builder(null, "Stop", press(Pressed.STOP, first.run.orEmpty(), 7)).build())
        return builder.build()
    }

    companion object {
        const val WORK = "work"
        const val ASK = "ask"
        const val DONE = "done"
        const val WORK_ID = 1
        const val ASK_ID = 2
        const val DONE_ID = 3
    }
}

/** Keeps the line open while the app is out of sight and something runs. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlinx.coroutines.FlowPreview::class)
class Watcher : Service() {
    private var work: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val hub = (application as BleepApp).hub
        val home = hub.remote.value?.home?.value ?: Home()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING else 0
        val began = runCatching { ServiceCompat.startForeground(this, Notes.WORK_ID, hub.notes.working(home, Reach.HERE), type) }.isSuccess
        if (!began) {
            stopSelf()
            return START_NOT_STICKY
        }
        hub.listening.value = true
        work?.cancel()
        work = hub.scope.launch {
            launch {
                hub.remote.flatMapLatest { source -> if (source == null) emptyFlow() else combine(source.home, source.reach) { list, reach -> list to reach } }.sample(900).collect { (list, reach) ->
                    getSystemService(NotificationManager::class.java).notify(Notes.WORK_ID, hub.notes.working(list, reach))
                }
            }
            // Lets go a little after the last answer, unless it was asked to stay.
            combine(hub.remote.flatMapLatest { it?.home ?: emptyFlow() }, hub.settings, hub.inFront) { list, set, front ->
                front || (list.threads.none { it.run != null } && !set.stayConnected)
            }.collectLatest { over ->
                if (over) {
                    delay(4_000)
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        work?.cancel()
        (application as BleepApp).hub.listening.value = false
        super.onDestroy()
    }
}

/** A button on a notification. */
class Pressed : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val hub = (context.applicationContext as BleepApp).hub
        val id = intent.getStringExtra(ID)?.ifEmpty { null } ?: return
        if (intent.action == ALLOW && context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        val source = hub.remote.value ?: return
        val pending = goAsync()
        hub.scope.launch {
            try {
                when (intent.action) {
                    STOP -> source.stop("", id)
                    ALLOW, DENY -> {
                        source.answer(id, intent.action == ALLOW)
                        context.getSystemService(NotificationManager::class.java).cancel(id, Notes.ASK_ID)
                    }
                }
            } catch (_: java.io.IOException) {
                // The notification stays, so the question is not lost.
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ID = "id"
        const val STOP = "app.bleep.STOP"
        const val ALLOW = "app.bleep.ALLOW"
        const val DENY = "app.bleep.DENY"
    }
}

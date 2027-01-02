// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import app.taude.cloud.Join
import app.taude.data.Here
import app.taude.data.Home
import app.taude.data.Reach
import app.taude.data.Row
import app.taude.data.Tabs
import app.taude.nav.Place
import app.taude.phone.Fetch
import app.taude.phone.Own
import app.taude.phone.Pace
import app.taude.ui.STEP_NAMES
import app.taude.ui.askLine
import app.taude.ui.askTitle
import app.taude.ui.seenWhole
import app.taude.ui.because
import app.taude.ui.doing
import app.taude.ui.loadingWords
import app.taude.ui.modelName
import app.taude.ui.wishOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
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
        manager.createNotificationChannel(NotificationChannel(WORK, "Ongoing activity", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        manager.createNotificationChannel(NotificationChannel(ASK, "Approval requests", NotificationManager.IMPORTANCE_HIGH))
        manager.createNotificationChannel(NotificationChannel(DONE, "Completed responses", NotificationManager.IMPORTANCE_DEFAULT))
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

    private fun press(what: String, id: String, code: Int, open: Int = PendingIntent.FLAG_IMMUTABLE): PendingIntent = PendingIntent.getBroadcast(
        app, code, Intent(app, Pressed::class.java).setAction(what).putExtra(Pressed.ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or open,
    )

    /** Android puts what was written into the intent, so this one may be changed. */
    private fun reply(row: Row) = NotificationCompat.Action.Builder(
        null, "Reply", press(Pressed.REPLY, row.id, row.id.hashCode(), if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
    ).addRemoteInput(RemoteInput.Builder(Pressed.WORDS).setLabel("Reply").build())
        .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false).setAuthenticationRequired(true).build()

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
            val note = base(ASK, row).setSilent(quiet).setContentTitle("Action required")
                .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH)
            runCatching { manager.notify(ask.id, ASK_ID, note.build()) }
            return
        }
        val wish = wishOf(ask.tool, ask.args, ask.paths)
        val short = seenWhole(ask, wish)
        val lines = listOf(wish.text) + wish.dangers
        val note = base(ASK, row).setSilent(quiet).setSubText(home.projects.firstOrNull { it.id == row.project }?.name)
            .setContentText(askLine(ask, wish))
            .setStyle(NotificationCompat.BigTextStyle().bigText("${askTitle(ask)}\n${lines.joinToString("\n").take(700)}"))
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH)
            // What it is about stays private on a locked phone.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden(ASK, "Action required"))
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
    private val shut get() = hub.guard.lock.value != null

    /** The response stays in sight with the reply under it, until the next one takes its place. */
    fun replied(id: String, words: String, problem: String? = null) {
        val row = hub.home.value.threads.firstOrNull { it.id == id } ?: return manager.cancel(id, DONE_ID)
        done(row, words, problem)
    }

    private fun done(row: Row, said: String? = null, problem: String? = null) {
        if (shut) {
            val note = base(DONE, row).setContentTitle(if (row.state == Row.FAILED) "Response failed" else "Response ready")
            runCatching { manager.notify(row.id, DONE_ID, note.build()) }
            return
        }
        val note = base(DONE, row).setContentText(if (row.state == Row.FAILED) "Response failed" else row.line.trim().ifBlank { "Response ready" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (row.state == Row.FAILED) "Response failed" else row.line.trim()))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden(DONE, if (row.state == Row.FAILED) "Response failed" else "Response ready"))
        if (hub.sourceOf(row.id)?.mayWrite == true) note.addAction(reply(row))
        if (said != null) note.setRemoteInputHistory(listOfNotNull(problem, said).toTypedArray()).setSilent(problem == null)
        runCatching { manager.notify(row.id, DONE_ID, note.build()) }
    }

    private fun quiet() = NotificationCompat.Builder(app, WORK).setSmallIcon(R.drawable.sign).setColor(app.getColor(R.color.logo)).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)

    private fun page(tab: String?, code: Int) = PendingIntent.getActivity(
        app, code, Intent(app, MainActivity::class.java).apply { if (tab != null) setAction("tab-$tab").putExtra(MainActivity.TAB, tab) },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** A download, with how far it is. */
    fun loading(fetches: List<Fetch>, paces: Map<String, Pace>): Notification {
        val builder = quiet().setContentIntent(page(Tabs.MODELS, 2))
        val some = fetches.filter { !it.paused && it.problem == null }
        val first = some.firstOrNull { paces[it.id]?.let { pace -> pace.speed > 0 } == true } ?: some.firstOrNull() ?: return builder.setContentTitle("Download").build()
        val pace = paces[first.id]
        builder.setContentTitle(modelName(first.name) + if (some.size > 1) " and ${some.size - 1} more" else "").setContentText(loadingWords(first, pace))
        val done = pace?.done ?: 0
        if (first.size > 0) builder.setProgress(1000, (done * 1000 / first.size).toInt(), pace?.what == Pace.CHECKING)
        return builder.addAction(NotificationCompat.Action.Builder(null, "Pause", press(Pressed.PAUSE, first.id, 8)).build()).build()
    }

    /** A model that came in while the app was out of sight. */
    fun ready(own: Own) {
        val note = NotificationCompat.Builder(app, DONE).setSmallIcon(R.drawable.sign).setColor(app.getColor(R.color.logo)).setAutoCancel(true)
            .setContentTitle("${modelName(own.name)} is ready").setContentText("Downloaded to this phone").setContentIntent(page(Tabs.MODELS, 2))
        runCatching { manager.notify(own.id, DONE_ID, note.build()) }
    }

    private fun toCloud() = PendingIntent.getActivity(
        app, 9, Intent(app, MainActivity::class.java).setAction("cloud").putExtra(MainActivity.CLOUD, true),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** How setting up a cloud machine ended, while the app was out of sight. */
    fun joined(at: Join) {
        val (title, text) = when (at) {
            is Join.Done -> "${at.computer.name} is ready" to if (at.renewed) "Update complete" else "Ready for coding sessions"
            is Join.Broken -> because(at.why, at.there).first to "Tap for details"
            else -> return
        }
        val note = NotificationCompat.Builder(app, DONE).setSmallIcon(R.drawable.sign).setColor(app.getColor(R.color.logo)).setAutoCancel(true)
            .setContentTitle(title).setContentText(text).setContentIntent(toCloud())
        runCatching { manager.notify("cloud", DONE_ID, note.build()) }
    }

    /** The one line that stays while something runs. It is updated and never makes a sound again. */
    fun working(home: Home, reach: Reach): Notification {
        val rows = home.threads.filter { it.run != null }
        val first = rows.firstOrNull()
        val builder = quiet()
        if (first == null) {
            // A private chat is in no list, and its line says no more than that.
            if (hub.here.running.value.isNotEmpty()) return builder.setContentTitle("Generating a response").setContentIntent(page(null, 1)).setProgress(0, 0, true).build()
            if (hub.album.busy) return builder.setContentTitle("Generating an image").setContentIntent(page(Tabs.IMAGES, 1)).setProgress(0, 0, true).build()
            (hub.joining.now.value as? Join.Working)?.let { at ->
                val step = STEP_NAMES.firstOrNull { it.first == at.now.step }?.second
                return builder.setContentTitle((if (at.there.python.isEmpty()) "Setting up " else "Updating ") + at.spot.host).setContentText(if (at.waiting) "Waiting for the connection" else step)
                    .setContentIntent(toCloud()).setProgress(0, 0, !at.waiting).build()
            }
            if (Build.VERSION.SDK_INT < 34 && hub.phone.loads()) return loading(hub.phone.shelf.fetches.value, hub.phone.shelf.paces.value)
            return builder.setContentTitle(if (hub.remote.value == null) "No active tasks" else if (reach == Reach.AWAY) "Waiting for your computer" else "Connected to your computer").setContentIntent(page(null, 1)).build()
        }
        if (shut) builder.setContentTitle(if (rows.all { it.ask != null }) "Action required" else "Working")
        else builder.setContentTitle(if (rows.size > 1) "${first.title} and ${rows.size - 1} more" else first.title).setContentText(if (first.ask != null) "Waiting for your input" else doing(first))
        builder.setContentIntent(open(first))
        // Nothing moves while everything waits for the person.
        if (rows.any { it.ask == null }) builder.setProgress(0, 0, true)
        if (rows.size == 1 && hub.sourceOf(first.id)?.mayWrite == true) builder.addAction(NotificationCompat.Action.Builder(null, "Stop", press(Pressed.STOP, first.run.orEmpty(), 7)).build())
        return builder.build()
    }

    companion object {
        const val WORK = "work"
        const val ASK = "ask"
        const val DONE = "done"
        const val WORK_ID = 1
        const val ASK_ID = 2
        const val DONE_ID = 3
        const val LOAD_ID = 4
    }
}

/**
 * Keeps the phone awake for what goes on while the app is out of sight: answers from the computer, answers a model
 * writes on this very phone or behind a key, pictures made with a key, a cloud machine being set up, and on older phones downloads.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlinx.coroutines.FlowPreview::class)
class Watcher : Service() {
    private var work: Job? = null
    private var kind = 0

    /** The phone gives an app only some hours a day for what goes over the network, and they are used up. */
    private var spent = false
    private val hub get() = (application as TaudeApp).hub
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "taude:answer").apply { setReferenceCounted(false) } }

    override fun onBind(intent: Intent?): IBinder? = null

    /** What the phone has to be told about it. */
    private fun kindNow(home: Home): Int {
        if (Build.VERSION.SDK_INT < 34) return 0
        val models = hub.here.running.value.values
        var all = 0
        if (models.any { it.startsWith(Here.PHONE) }) all = all or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        if (!spent && (hub.album.busy || hub.joining.now.value is Join.Working || models.any { !it.startsWith(Here.PHONE) })) all = all or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        if (hub.remote.value != null && (hub.settings.value.stayConnected || home.threads.any { it.run != null && !Place.isHere(it.id) })) all = all or ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
        return all
    }

    private fun show(home: Home, reach: Reach): Boolean {
        val note = hub.notes.working(home, reach)
        // In the moment after the last answer it stays what it was.
        val now = kindNow(home).let { if (it == 0) kind else it }
        if (kind != 0 && now == kind) {
            getSystemService(NotificationManager::class.java).notify(Notes.WORK_ID, note)
            return true
        }
        val type = if (now == 0 && Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING else now
        return runCatching { ServiceCompat.startForeground(this, Notes.WORK_ID, note, type) }.isSuccess.also { if (it) kind = type }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!show(hub.home.value, Reach.HERE)) {
            stopSelf()
            return START_NOT_STICKY
        }
        hub.listening.value = true
        work?.cancel()
        // What is asked for from this phone itself.
        val mine = combine(hub.here.running, hub.album.making, hub.joining.now, hub.outgoing) { runs, pictures, join, out ->
            runs.isNotEmpty() || pictures.any { it.problem == null } || join is Join.Working || out.any { it.problem == null && !it.waiting }
        }
        work = hub.scope.launch {
            launch {
                val loads = if (Build.VERSION.SDK_INT < 34) hub.phone.shelf.paces else flowOf(null)
                combine(hub.home, hub.remote.flatMapLatest { it?.reach ?: flowOf(Reach.HERE) }, combine(mine, hub.joining.now) { _, join -> join }, loads) { list, reach, _, _ -> list to reach }.sample(900).collect { (list, reach) -> show(list, reach) }
            }
            launch {
                // The network brings the phone back by itself, but nobody else keeps it awake while it thinks.
                mine.combine(if (Build.VERSION.SDK_INT < 34) hub.phone.shelf.fetches else flowOf(null)) { busy, _ -> busy || Build.VERSION.SDK_INT < 34 && hub.phone.loads() }.distinctUntilChanged().collectLatest { on ->
                    if (!on) return@collectLatest if (awake.isHeld) awake.release() else Unit
                    while (true) {
                        awake.acquire(10 * 60_000L)
                        delay(9 * 60_000L)
                    }
                }
            }
            launch {
                var before: Join? = null
                hub.joining.now.collect { at ->
                    if (before is Join.Working && at !is Join.Working && !hub.inFront.value && hub.settings.value.tellDone) hub.notes.joined(at)
                    before = at
                }
            }
            // Lets go a little after the last answer, unless it was asked to stay.
            val loads = if (Build.VERSION.SDK_INT < 34) hub.phone.shelf.fetches else flowOf(emptyList())
            combine(hub.home, mine, hub.settings, hub.inFront, loads) { list, busy, set, front, fetches ->
                front || list.threads.none { it.run != null } && !busy && fetches.none { !it.paused && it.problem == null } && !(set.stayConnected && hub.remote.value != null)
            }.distinctUntilChanged().collectLatest { over ->
                if (over) {
                    delay(4_000)
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        spent = true
        kind = 0
        if (kindNow(hub.home.value) == 0 || !show(hub.home.value, Reach.HERE)) stopSelf()
    }

    override fun onDestroy() {
        work?.cancel()
        if (awake.isHeld) awake.release()
        hub.listening.value = false
        super.onDestroy()
    }
}

/** A button on a notification. */
class Pressed : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val hub = (context.applicationContext as TaudeApp).hub
        val id = intent.getStringExtra(ID)?.ifEmpty { null } ?: return
        if (intent.action == ALLOW && context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        val pending = goAsync()
        hub.scope.launch {
            try {
                when (intent.action) {
                    REPLY -> RemoteInput.getResultsFromIntent(intent)?.getCharSequence(WORDS)?.trim()?.toString()?.ifEmpty { null }?.let { words -> hub.scope.launch { hub.reply(id, words) } }
                    STOP -> hub.home.value.threads.firstOrNull { it.run == id }?.let { hub.sourceOf(it.id)?.stop(it.id, id) }
                    PAUSE -> hub.phone.shelf.pause(id)
                    ALLOW, DENY -> {
                        hub.remote.value?.answer(id, intent.action == ALLOW)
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
        const val WORDS = "words"
        const val REPLY = "app.taude.REPLY"
        const val STOP = "app.taude.STOP"
        const val PAUSE = "app.taude.PAUSE"
        const val ALLOW = "app.taude.ALLOW"
        const val DENY = "app.taude.DENY"
    }
}

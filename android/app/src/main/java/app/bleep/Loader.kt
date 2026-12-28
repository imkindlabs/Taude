// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/**
 * Keeps a download going while the app is out of sight, for hours if it takes that long. The phone itself wakes
 * it when the right network is there, so one that waits for Wi-Fi goes on at home without anybody opening the app.
 * Older phones have no such thing; there the [Watcher] stays awake for it.
 */
@RequiresApi(34)
@OptIn(kotlinx.coroutines.FlowPreview::class)
class Loader : JobService() {
    private var work: Job? = null

    override fun onStartJob(asked: JobParameters): Boolean {
        val hub = (application as BleepApp).hub
        val shelf = hub.phone.shelf
        fun note() = hub.notes.loading(shelf.fetches.value, shelf.paces.value)
        setNotification(asked, Notes.LOAD_ID, note(), JOB_END_NOTIFICATION_POLICY_REMOVE)
        if (!hub.phone.loads()) return false
        work = hub.scope.launch(Dispatchers.Main) {
            val shown = launch {
                combine(shelf.fetches, shelf.paces) { _, _ -> }.sample(1_000).collect { getSystemService(NotificationManager::class.java).notify(Notes.LOAD_ID, note()) }
            }
            shelf.fetches.first { !hub.phone.loads() }
            shown.cancel()
            jobFinished(asked, false)
        }
        return true
    }

    /** The network went, or the phone needs a rest: it asks again by itself. Whoever stopped it by hand meant it. */
    override fun onStopJob(asked: JobParameters): Boolean {
        work?.cancel()
        val hub = (application as BleepApp).hub
        if (asked.stopReason != JobParameters.STOP_REASON_USER) return hub.phone.loads()
        hub.phone.shelf.run { fetches.value.forEach { pause(it.id) } }
        return false
    }

    companion object {
        private const val ID = 1

        /** Has to be called while the app is in sight; the phone does not allow it from behind. */
        fun ask(context: Context, bytes: Long, anyNet: Boolean) {
            if (Build.VERSION.SDK_INT < 34) return
            val net = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).apply { if (!anyNet) addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) }.build()
            val job = JobInfo.Builder(ID, ComponentName(context, Loader::class.java)).setUserInitiated(true).setRequiredNetwork(net).setEstimatedNetworkBytes(bytes, 0).build()
            runCatching { context.getSystemService(JobScheduler::class.java).schedule(job) }
        }
    }
}

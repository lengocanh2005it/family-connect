package com.familyconnect.app.core.location

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * F24 (P2, not scheduled): keeps [ShareUpdateLoop] running after the user leaves the app, with an ongoing
 * notification and a Stop action. Disabled: [ENABLED] is false and the manifest entry has `enabled="false"`.
 *
 * TODO(F24): before enabling, the spec needs (1) the explanation screen shown before the service starts,
 * (2) the POST_NOTIFICATIONS request on Android 13+, (3) notification copy and icon, (4) one owner of the loop
 * (MainActivity also runs it while visible; two runs would send twice), and (5) tests on the team's devices. Platform rules (developer.android.com, "Foreground service types" and "Restrictions on
 * starting a foreground service from the background"): declare FOREGROUND_SERVICE and
 * FOREGROUND_SERVICE_LOCATION, hold fine or coarse location, and start it only while an activity is visible:
 * on Android 14+ a `location` service created from the background throws SecurityException.
 * ACCESS_BACKGROUND_LOCATION stays out of the MVP (F05).
 */
@AndroidEntryPoint
internal class ShareForegroundService : Service() {
    @Inject lateinit var sessions: ShareSessionRepository
    @Inject lateinit var updates: ShareUpdateLoop

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!ENABLED) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            scope.launch {
                sessions.stop()
                stopSelf()
            }
            return START_NOT_STICKY
        }
        // ServiceCompat drops the type below API 29, so the inlined constant is safe on API 26-28.
        @SuppressLint("InlinedApi")
        val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        scope.launch {
            launch { updates.run() }
            sessions.activeShare.collect { if (it == null) stopSelf() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val channel = NotificationChannel(CHANNEL_ID, "Location sharing", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val stop = PendingIntent.getService(
            this,
            0,
            Intent(this, ShareForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Sharing your location")
            .setContentText("Your family can see where you are until the share ends.")
            .setOngoing(true)
            .addAction(0, "Stop", stop)
            .build()
    }

    companion object {
        /** TODO(F24): flip only together with the manifest entry once the spec covers the items above. */
        const val ENABLED = false
        private const val ACTION_STOP = "com.familyconnect.app.action.STOP_SHARING"
        private const val CHANNEL_ID = "location_sharing"
        private const val NOTIFICATION_ID = 24

        /** Call only from a visible activity (see the class comment). Does nothing while [ENABLED] is false. */
        fun start(context: Context) {
            if (ENABLED) context.startForegroundService(Intent(context, ShareForegroundService::class.java))
        }
    }
}

package com.familyconnect.app.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.resolve
import dagger.hilt.android.AndroidEntryPoint
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@AndroidEntryPoint
internal class ShareForegroundService : Service() {
    @Inject lateinit var sharing: LocationSharingController
    @Inject lateinit var background: BackgroundSharing
    @Inject lateinit var clock: Clock

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stopRequested = MutableStateFlow(false)
    private var run: Job? = null
    private var latestStartId = 0

    /** A context that follows the app's chosen language, also below Android 13. */
    private val localizedContext: Context get() = ContextCompat.getContextForLanguage(this)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        val running = run?.isActive == true
        when {
            intent?.action == ACTION_STOP -> if (running) requestStop() else stopSelf(startId)
            !running -> startRun()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startRun() {
        val active = sharing.state.value as? LocationSharingState.Active
        if (active == null || active.shareId != background.requestedShareId.value) {
            stopSelf(latestStartId)
            return
        }
        stopRequested.value = false
        if (!enterForeground(active)) {
            background.startFailed()
            stopSelf(latestStartId)
            return
        }
        notifications().cancel(END_NOTIFICATION_ID)
        run = scope.launch {
            val updates = launch { keepNotificationCurrent() }
            val end = withWakeLock(Duration.between(clock.instant(), active.expiresAt)) {
                background.run(active.shareId, ::access)
            }
            updates.cancel()
            ServiceCompat.stopForeground(this@ShareForegroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            endNotificationText(end)?.let { postNotification(END_NOTIFICATION_ID, it, ongoing = false) }
            stopSelf(latestStartId)
        }
    }

    @SuppressLint("InlinedApi")
    private fun enterForeground(active: LocationSharingState.Active): Boolean {
        createChannel()
        val text = shareNotificationText(active, stopRequested = false, ZoneId.systemDefault())
        return try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(text, ongoing = true), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    private fun requestStop() {
        if (stopRequested.value) return
        stopRequested.value = true
        scope.launch {
            sharing.stopSharing()
            stopRequested.value = false
        }
    }

    private suspend fun keepNotificationCurrent() {
        combine(sharing.state, stopRequested) { state, stopping ->
            shareNotificationText(state, stopping, ZoneId.systemDefault())
        }.distinctUntilChanged().collect { postNotification(NOTIFICATION_ID, it, ongoing = true) }
    }

    @SuppressLint("NotificationPermission")
    private fun postNotification(id: Int, content: ShareNotificationText, ongoing: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        notifications().notify(id, notification(content, ongoing))
    }

    private suspend fun <T> withWakeLock(remaining: Duration, block: suspend () -> T): T {
        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FamilyConnect::ShareForegroundService")
        lock.acquire(remaining.toMillis().coerceAtLeast(1))
        try {
            return block()
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    private fun access(): BackgroundAccess {
        val precise = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        return BackgroundAccess(
            hasLocation = precise || granted(Manifest.permission.ACCESS_COARSE_LOCATION),
            precise = precise,
            notificationsVisible = notificationsVisible(this),
        )
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun notifications() = getSystemService(NotificationManager::class.java)

    private fun createChannel() = notifications().createNotificationChannel(
        NotificationChannel(CHANNEL_ID, localizedContext.getString(R.string.notification_channel_location_sharing), NotificationManager.IMPORTANCE_LOW),
    )

    private fun notification(content: ShareNotificationText, ongoing: Boolean): Notification {
        val title = content.title.resolve(localizedContext)
        val text = content.textParts.joinToString(" · ") { it.resolve(localizedContext) }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_location)
            .setContentTitle(title)
            .setContentText(text.ifEmpty { null })
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            builder.setContentIntent(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE))
        }
        if (ongoing && !stopRequested.value) {
            val stop = Intent(this, ShareForegroundService::class.java).setAction(ACTION_STOP)
            builder.addAction(0, localizedContext.getString(R.string.notification_action_stop), PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE))
        }
        return builder.build()
    }

    companion object {
        private const val ACTION_STOP = "com.familyconnect.app.action.STOP_SHARING"
        private const val CHANNEL_ID = "location_sharing"
        private const val NOTIFICATION_ID = 24
        private const val END_NOTIFICATION_ID = 25

        fun start(context: Context): Boolean = try {
            context.startService(Intent(context, ShareForegroundService::class.java)) != null
        } catch (_: IllegalStateException) {
            false
        }

        fun clearEndNotification(context: Context) = NotificationManagerCompat.from(context).cancel(END_NOTIFICATION_ID)

        fun notificationsVisible(context: Context): Boolean {
            val manager = NotificationManagerCompat.from(context)
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
        }
    }
}

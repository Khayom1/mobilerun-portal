package com.mobilerun.portal.skydive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import com.mobilerun.portal.R
import com.mobilerun.portal.ui.portalText

/** Android-decorated notification; four controls remain in the drawer, not in the capture overlay. */
internal object SkydiveNotification {
    const val CHANNEL = "skydive"
    const val EXTRA_TOKEN = "notification_session_token"
    private const val ACTION_PREFIX = "com.khayom.missminutes.notification."

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)
    private fun channel(context: Context) {
        val manager = manager(context) ?: return
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL,
                context.portalText(R.string.skydive_channel), NotificationManager.IMPORTANCE_LOW))
        }
    }

    fun available(context: Context): Boolean {
        channel(context)
        val manager = manager(context) ?: return false
        return manager.areNotificationsEnabled() &&
            (manager.getNotificationChannel(CHANNEL)?.importance ?: NotificationManager.IMPORTANCE_NONE) != NotificationManager.IMPORTANCE_NONE
    }

    fun action(intent: Intent?): NotificationControl? {
        val raw = intent?.action ?: return null
        if (!raw.startsWith(ACTION_PREFIX)) return null
        return NotificationControl.entries.firstOrNull { raw == ACTION_PREFIX + it.name }
    }

    private fun pending(context: Context, token: String, control: NotificationControl): PendingIntent {
        val target = if (control == NotificationControl.KEYBOARD) SkydiveSayActivity::class.java else SkydiveService::class.java
        val intent = Intent(context, target)
            .setAction(ACTION_PREFIX + control.name)
            // Unique session data prevents an old notification action from being rebound to a new session.
            .setData(Uri.parse("missminutes://control/$token/${control.name}"))
            .putExtra(EXTRA_TOKEN, token)
        return if (control == NotificationControl.KEYBOARD) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            PendingIntent.getActivity(context, control.ordinal, intent, PendingIntent.FLAG_IMMUTABLE)
        } else PendingIntent.getService(context, control.ordinal, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    fun build(context: Context, token: String, state: NotificationControlState, status: String): Notification {
        channel(context)
        val open = PendingIntent.getActivity(context, 0, Intent(context, com.mobilerun.portal.ui.MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val recordStatus = when (state.recording) {
            NotificationRecording.IDLE -> null
            NotificationRecording.STARTING -> R.string.skydive_record_starting
            NotificationRecording.ACTIVE -> R.string.skydive_record_active
            NotificationRecording.STOPPING -> R.string.skydive_record_stopping
        }
        val description = if (recordStatus == null) status else "$status • ${context.portalText(recordStatus)}"
        fun views(expanded: Boolean) = RemoteViews(context.packageName, R.layout.skydive_notification_controls).apply {
            setTextViewText(R.id.notification_control_status, description)
            setViewVisibility(R.id.notification_control_status, if (expanded) View.VISIBLE else View.GONE)
            fun bind(id: Int, icon: Int, label: Int, control: NotificationControl?) {
                setImageViewResource(id, icon)
                setContentDescription(id, context.portalText(label))
                setOnClickPendingIntent(id, control?.let { pending(context, token, it) })
            }
            val wait = R.string.skydive_notification_controls_wait
            bind(R.id.notification_control_mic,
                if (state.muted) R.drawable.ic_notify_mic_off else R.drawable.ic_notify_mic,
                if (!state.live) wait else if (state.muted) R.string.skydive_unmute else R.string.skydive_mute,
                state.microphone)
            bind(R.id.notification_control_keyboard, R.drawable.ic_notify_keyboard,
                if (state.live) R.string.skydive_type else wait, state.keyboard)
            val icon = when (state.recording) {
                NotificationRecording.IDLE -> R.drawable.ic_notify_record
                NotificationRecording.ACTIVE -> R.drawable.ic_notify_record_active
                NotificationRecording.STARTING, NotificationRecording.STOPPING -> R.drawable.ic_notify_record_busy
            }
            val label = when (state.recording) {
                NotificationRecording.IDLE -> if (state.live) R.string.skydive_record_start else wait
                NotificationRecording.STARTING, NotificationRecording.ACTIVE -> R.string.skydive_record_stop
                NotificationRecording.STOPPING -> R.string.skydive_record_stopping
            }
            bind(R.id.notification_control_record, icon, label, state.record)
            bind(R.id.notification_control_stop, R.drawable.ic_notify_stop,
                R.string.skydive_notification_end, state.stop)
        }
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_skydive)
            .setContentTitle(context.portalText(R.string.skydive_notification_title))
            .setContentText(description)
            .setContentIntent(open)
            .setCustomContentView(views(false))
            .setCustomBigContentView(views(true))
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            // Some Android builds allow dismissing ongoing notifications: never leave an invisible session.
            .setDeleteIntent(pending(context, token, NotificationControl.END))
            .build()
    }
}

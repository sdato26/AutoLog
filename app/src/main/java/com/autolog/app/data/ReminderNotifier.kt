package com.autolog.app.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.autolog.app.MainActivity
import com.autolog.app.R
import com.autolog.app.domain.ServiceReminderStatus
import kotlin.math.abs

object ReminderNotifier {
    private const val PREFS = "reminder_notifications"
    private const val CHANNEL_ID = "service_reminders"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "\u041d\u0430\u043f\u043e\u043c\u0438\u043d\u0430\u043d\u0438\u044f \u043e \u0422\u041e",
            NotificationManager.IMPORTANCE_DEFAULT
        )
        manager.createNotificationChannel(channel)
    }

    fun hasPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun cancelFor(context: Context, reminderId: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(reminderId.hashCode())
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(reminderId).apply()
    }

    fun cancelAll(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        prefs.all.keys.forEach { key -> manager.cancel(key.hashCode()) }
        prefs.edit().clear().apply()
    }

    suspend fun process(context: Context, statuses: List<ServiceReminderStatus>) {
        ensureChannel(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val repository = SupabaseCarRepository()
        for (item in statuses) {
            val key = item.notification_key
            if (key == null || !item.notification_pending) {
                if (prefs.getString(item.id, null) != null) cancelFor(context, item.id)
                continue
            }
            if (prefs.getString(item.id, null) == key) continue
            if (!hasPermission(context)) continue
            show(context, item)
            prefs.edit().putString(item.id, key).apply()
            runCatching { repository.ackServiceNotification(item.id, key) }
        }
    }

    private fun show(context: Context, item: ServiceReminderStatus) {
        val noun = if (item.action == "inspect") "\u043f\u0440\u043e\u0432\u0435\u0440\u043a\u0438" else "\u0437\u0430\u043c\u0435\u043d\u044b"
        val text = when {
            item.remaining_km != null && item.remaining_km < 0 ->
                "\u0421\u0440\u043e\u043a $noun \u043f\u0440\u043e\u043f\u0443\u0449\u0435\u043d \u043d\u0430 ${abs(item.remaining_km)} \u043a\u043c"
            item.remaining_days != null && item.remaining_days < 0 ->
                "\u0421\u0440\u043e\u043a $noun \u043f\u0440\u043e\u043f\u0443\u0449\u0435\u043d \u043d\u0430 ${abs(item.remaining_days)} \u0434\u043d."
            item.remaining_km == 0L || item.remaining_days == 0L ->
                "\u041f\u043e\u0440\u0430 \u043e\u0431\u0441\u043b\u0443\u0436\u0438\u0432\u0430\u0442\u044c \u0441\u0435\u0433\u043e\u0434\u043d\u044f"
            item.remaining_km != null ->
                "\u041e\u0441\u0442\u0430\u043b\u043e\u0441\u044c ${item.remaining_km} \u043a\u043c \u0434\u043e \u0441\u0440\u043e\u043a\u0430"
            item.remaining_days != null ->
                "\u041e\u0441\u0442\u0430\u043b\u043e\u0441\u044c ${item.remaining_days} \u0434\u043d. \u0434\u043e \u0441\u0440\u043e\u043a\u0430"
            else -> "\u0422\u0440\u0435\u0431\u0443\u0435\u0442\u0441\u044f \u043e\u0431\u0441\u043b\u0443\u0436\u0438\u0432\u0430\u043d\u0438\u0435"
        }
        val intent = Intent(context, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            context,
            item.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(item.title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(item.id.hashCode(), notification)
    }
}

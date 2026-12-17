package com.autolog.app.data

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.jan.supabase.auth.auth
import com.autolog.app.R
import java.time.Duration
import java.time.LocalTime
import java.util.concurrent.TimeUnit

enum class MileageReminderPeriod(val days: Long, val title: String) {
    DAILY(1, "День"),
    WEEKLY(7, "Неделя"),
    MONTHLY(30, "Месяц")
}

object MileageReminder {
    private const val PREFS = "app_settings"
    private const val KEY = "mileage_reminder_period"
    private const val HOUR_KEY = "mileage_reminder_hour"
    private const val MINUTE_KEY = "mileage_reminder_minute"
    private const val CHANNEL_ID = "service_reminders"
    private const val NOTIFICATION_ID = 901001
    const val WORK_NAME = "mileage_reminder"
    const val DEFAULT_HOUR = 12
    const val DEFAULT_MINUTE = 0

    fun getPeriod(context: Context): MileageReminderPeriod? {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        return stored?.let { value -> MileageReminderPeriod.entries.firstOrNull { it.name == value } }
    }

    fun setPeriod(context: Context, period: MileageReminderPeriod?) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (period == null) {
            editor.remove(KEY).apply()
            cancel(context)
        } else {
            editor.putString(KEY, period.name).apply()
            schedule(context, period)
        }
    }

    fun getTime(context: Context): Pair<Int, Int> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getInt(HOUR_KEY, DEFAULT_HOUR) to prefs.getInt(MINUTE_KEY, DEFAULT_MINUTE)
    }

    fun setTime(context: Context, hour: Int, minute: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(HOUR_KEY, hour)
            .putInt(MINUTE_KEY, minute)
            .apply()
        getPeriod(context)?.let { schedule(context, it) }
    }

    fun sync(context: Context) {
        val period = getPeriod(context)
        if (period != null) schedule(context, period) else cancel(context)
    }

    private fun schedule(context: Context, period: MileageReminderPeriod) {
        val (hour, minute) = getTime(context)
        val now = java.time.ZonedDateTime.now()
        var next = now.with(LocalTime.of(hour, minute))
        if (!next.isAfter(now)) next = next.plusDays(1)
        val delay = Duration.between(now, next)
        val request = PeriodicWorkRequestBuilder<MileageReminderWorker>(period.days, TimeUnit.DAYS)
            .setInitialDelay(delay)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    private fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    fun showMileageReminder(context: Context) {
        ReminderNotifier.ensureChannel(context)
        if (!ReminderNotifier.hasPermission(context)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("\u041f\u043e\u0440\u0430 \u0432\u043d\u0435\u0441\u0442\u0438 \u043f\u0440\u043e\u0431\u0435\u0433")
            .setContentText("\u041e\u0442\u043a\u0440\u043e\u0439\u0442\u0435 AutoLog \u0438 \u0437\u0430\u043f\u0438\u0448\u0438\u0442\u0435 \u0430\u043a\u0442\u0443\u0430\u043b\u044c\u043d\u044b\u0439 \u043f\u0440\u043e\u0431\u0435\u0433 \u043c\u0430\u0448\u0438\u043d\u044b")
            .setAutoCancel(true)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, notification)
    }
}

class MileageReminderWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (SupabaseProvider.client.auth.currentSessionOrNull() == null) {
            return Result.success()
        }
        MileageReminder.showMileageReminder(applicationContext)
        return Result.success()
    }
}

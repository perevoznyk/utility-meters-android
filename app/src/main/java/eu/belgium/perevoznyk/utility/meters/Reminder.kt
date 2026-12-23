package eu.belgium.perevoznyk.utility.meters

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import eu.belgium.perevoznyk.utility.meters.core.Settings
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

private const val FIRE = "eu.belgium.perevoznyk.utility.meters.REMIND"

object Reminder {
    /** Days 29-31 fall back to the last day of shorter months. */
    fun next(s: Settings, now: LocalDateTime): LocalDateTime {
        fun at(m: YearMonth) = m.atDay(minOf(s.reminderDay, m.lengthOfMonth())).atTime(s.reminderHour, s.reminderMinute)
        val this_ = at(YearMonth.from(now))
        return if (this_.isAfter(now)) this_ else at(YearMonth.from(now).plusMonths(1))
    }

    fun schedule(context: Context, s: Settings) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context, 1, Intent(context, ReminderReceiver::class.java).setAction(FIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarms.cancel(intent)
        if (!s.reminderOn) return
        val time = next(s, LocalDateTime.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // Inexact on purpose: no exact-alarm permission needed; may arrive a few minutes late.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val settings = runCatching { Store(context).load().second }.getOrDefault(Settings())
        if (intent.action == FIRE && settings.reminderOn) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel("readings", "Reading reminder", NotificationManager.IMPORTANCE_DEFAULT),
            )
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
            nm.notify(
                1,
                Notification.Builder(context, "readings")
                    .setSmallIcon(R.drawable.ic_gauge)
                    .setContentTitle("Time to read your meters")
                    .setContentText("Record electricity, gas and water.")
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build(),
            )
        }
        Reminder.schedule(context, settings)
    }
}

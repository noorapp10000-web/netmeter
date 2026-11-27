package com.seif.netmeter

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import java.util.Calendar
import kotlin.concurrent.thread

object Notifs {
    private const val CH = "daily_total"

    fun enabled(ctx: Context) = ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).getBoolean("notif", true)
    fun setEnabled(ctx: Context, v: Boolean) {
        ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).edit().putBoolean("notif", v).apply()
        schedule(ctx)
    }

    fun canExact(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        return (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
    }

    /** next local midnight (12:00 AM) */
    fun nextMidnight(): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun schedule(ctx: Context) {
        try { scheduleInner(ctx) } catch (e: Throwable) { android.util.Log.e("NetMeter", "schedule", e) }
    }

    private fun scheduleInner(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            ctx, 21, Intent(ctx, AlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.cancel(pi)
        if (!enabled(ctx)) return
        val at = nextMidnight()
        try {
            if (canExact(ctx)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                return
            }
        } catch (e: Throwable) { android.util.Log.e("NetMeter", "exact", e) }
        try {
            val show = PendingIntent.getActivity(
                ctx, 22, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
            return
        } catch (e: Throwable) { android.util.Log.e("NetMeter", "alarmclock", e) }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** Posts the total of the day that just ended (the alarm fires at 00:00). */
    fun show(ctx: Context, dayStart: Long, dayEnd: Long) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val d = Repo.load(ctx, dayStart, dayEnd, null)
        val total = d.wifi + d.mobile
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "NetMeter", NotificationManager.IMPORTANCE_DEFAULT))
        val open = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_day", dayStart)
        }
        val pi = PendingIntent.getActivity(ctx, 23, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = String.format(Lang.locale(), t("You used %s today across all networks"), Fmt.bytes(total))
        val n = NotificationCompat.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(t("Today's data usage"))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(7, n)
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        thread {
            try {
                Lang.load(context)
                val fired = System.currentTimeMillis()
                // the day that just ended: from the midnight before (fired - 1h) to the midnight just passed
                val c = Calendar.getInstance()
                c.timeInMillis = fired - 3_600_000L
                c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
                val start = c.timeInMillis
                c.add(Calendar.DAY_OF_YEAR, 1)
                val end = c.timeInMillis
                // book any unrecorded bytes to the day that ended
                Collector.collect(context, end - 1)
                Notifs.show(context, start, end)
            } finally {
                Notifs.schedule(context)
                pending.finish()
            }
        }
    }
}

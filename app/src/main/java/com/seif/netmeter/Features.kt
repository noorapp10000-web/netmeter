package com.seif.netmeter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.TrafficStats
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/* ---------- Home screen widget: today's usage ---------- */
class NmWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        update(context)
    }

    companion object {
        fun update(ctx: Context) {
            try {
                Lang.load(ctx)
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, NmWidget::class.java))
                if (ids.isEmpty()) return
                val z = ZoneId.systemDefault()
                val start = LocalDate.now(z).atStartOfDay(z).toInstant().toEpochMilli()
                val d = Repo.load(ctx, start, System.currentTimeMillis() + 1, null)
                val open = PendingIntent.getActivity(
                    ctx, 31, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                for (id in ids) {
                    val rv = RemoteViews(ctx.packageName, R.layout.widget)
                    rv.setTextViewText(R.id.w_title, "NetMeter  -  " + t("Today"))
                    rv.setTextViewText(R.id.w_total, Fmt.bytes(d.wifi + d.mobile))
                    rv.setTextViewText(R.id.w_sub, "Wi-Fi " + Fmt.bytes(d.wifi) + "   " + t("Mobile") + " " + Fmt.bytes(d.mobile))
                    rv.setOnClickPendingIntent(R.id.w_root, open)
                    mgr.updateAppWidget(id, rv)
                }
            } catch (e: Throwable) { android.util.Log.e("NetMeter", "widget", e) }
        }

        fun requestPin(ctx: Context): Boolean {
            return try {
                val mgr = AppWidgetManager.getInstance(ctx)
                if (mgr.isRequestPinAppWidgetSupported) mgr.requestPinAppWidget(ComponentName(ctx, NmWidget::class.java), null, null) else false
            } catch (e: Throwable) { false }
        }
    }
}

/* ---------- Live speed in a persistent notification ---------- */
class SpeedService : Service() {
    @Volatile private var run = false

    override fun onBind(i: Intent?): IBinder? = null

    private fun build(text: String, sub: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 32, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CH).setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(text).setContentText(sub).setOngoing(true).setOnlyAlertOnce(true)
            .setSilent(true).setShowWhen(false).setContentIntent(pi).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Lang.load(this)
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, t("Live speed"), NotificationManager.IMPORTANCE_LOW))
        val first = build(t("Live speed") + "...", "")
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NID, first, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(NID, first)
        } catch (e: Throwable) { android.util.Log.e("NetMeter", "fgs", e); stopSelf(); return START_NOT_STICKY }
        if (!run) {
            run = true
            Thread {
                var lr = TrafficStats.getTotalRxBytes(); var lt = TrafficStats.getTotalTxBytes()
                var lastT = SystemClock.elapsedRealtime(); var tick = 0
                var todayTxt = ""
                while (run) {
                    try { Thread.sleep(1000) } catch (e: InterruptedException) { break }
                    val now = SystemClock.elapsedRealtime()
                    val r = TrafficStats.getTotalRxBytes(); val tt = TrafficStats.getTotalTxBytes()
                    val dt = (now - lastT).coerceAtLeast(1) / 1000.0
                    val down = Math.max(0.0, (r - lr) / dt).toLong(); val up = Math.max(0.0, (tt - lt) / dt).toLong()
                    lr = r; lt = tt; lastT = now
                    if (tick++ % 10 == 0) {
                        try {
                            val z = ZoneId.systemDefault()
                            val s = LocalDate.now(z).atStartOfDay(z).toInstant().toEpochMilli()
                            todayTxt = t("Today") + ": " + Fmt.bytes(Repo.sum(this, s, System.currentTimeMillis() + 1))
                        } catch (e: Throwable) {}
                    }
                    val title = "\u2193 " + Fmt.bytes(down) + t("/s") + "    \u2191 " + Fmt.bytes(up) + t("/s")
                    nm.notify(NID, build(title, todayTxt))
                }
            }.start()
        }
        return START_STICKY
    }

    override fun onDestroy() { run = false; super.onDestroy() }

    companion object {
        const val CH = "live_speed"
        const val NID = 41
        fun enabled(ctx: Context) = ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).getBoolean("speed_notif", false)
        fun set(ctx: Context, on: Boolean) {
            ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).edit().putBoolean("speed_notif", on).apply()
            apply(ctx)
        }
        fun apply(ctx: Context) {
            try {
                val i = Intent(ctx, SpeedService::class.java)
                if (enabled(ctx)) ctx.startForegroundService(i) else ctx.stopService(i)
            } catch (e: Throwable) { android.util.Log.e("NetMeter", "speed svc", e) }
        }
    }
}

/* ---------- Per-app daily limits (alert only) ---------- */
object AppLimits {
    private fun p(ctx: Context) = ctx.getSharedPreferences("nm", Context.MODE_PRIVATE)
    fun all(ctx: Context): Map<Int, Int> {
        val s = p(ctx).getString("app_limits", "") ?: ""
        val m = LinkedHashMap<Int, Int>()
        s.split(",").forEach { e ->
            val a = e.split(":")
            if (a.size == 2) { val u = a[0].toIntOrNull(); val v = a[1].toIntOrNull(); if (u != null && v != null && v > 0) m[u] = v }
        }
        return m
    }
    fun set(ctx: Context, uid: Int, mb: Int) {
        val m = LinkedHashMap(all(ctx))
        if (mb <= 0) m.remove(uid) else m[uid] = mb
        p(ctx).edit().putString("app_limits", m.entries.joinToString(",") { it.key.toString() + ":" + it.value })
            .remove("lim_a_$uid").apply()
    }

    fun check(ctx: Context) {
        try {
            val lims = all(ctx)
            if (lims.isEmpty()) return
            val z = ZoneId.systemDefault()
            val today = LocalDate.now(z)
            val s = today.atStartOfDay(z).toInstant().toEpochMilli()
            val db = Db.get(ctx).readableDatabase
            for ((uid, mb) in lims) {
                var used = 0L
                db.rawQuery("SELECT COALESCE(SUM(rxb+txb),0) FROM usage WHERE uid=? AND ts>=?", arrayOf(uid.toString(), s.toString())).use { c ->
                    if (c.moveToFirst()) used = c.getLong(0)
                }
                val limit = mb * 1_000_000L
                val level = if (used >= limit) 2 else if (used >= limit * 9 / 10) 1 else 0
                val pr = p(ctx)
                val st = pr.getString("lim_a_$uid", "") ?: ""
                val prev = if (st.startsWith(today.toString() + ":")) st.substringAfter(":").toIntOrNull() ?: 0 else 0
                if (level > prev) {
                    pr.edit().putString("lim_a_$uid", today.toString() + ":" + level).apply()
                    Lang.load(ctx)
                    val name = Repo.appLabel(ctx, uid)
                    val title = if (level == 2) t("App limit reached") else t("App limit almost reached")
                    val text = String.format(Lang.locale(), t("%s used %s of its %s daily limit."), name, Fmt.bytes(used), Fmt.bytes(limit))
                    Notifs.postPublic(ctx, 1000 + uid, title, text)
                }
            }
        } catch (e: Throwable) { android.util.Log.e("NetMeter", "app limits", e) }
    }
}

/* ---------- Shareable stats card ---------- */
object ShareCard {
    fun build(ctx: Context, d: UiData, period: String): Bitmap {
        val w = 1080; val h = 1500
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(0xFF3A4BFF.toInt(), 0xFF6A4DF0.toInt(), 0xFF9B5CF6.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        val soft = Paint(Paint.ANTI_ALIAS_FLAG); soft.color = 0x22FFFFFF
        c.drawCircle(w.toFloat(), 0f, 520f, soft); c.drawCircle(0f, h.toFloat(), 460f, soft)
        fun paint(size: Float, bold: Boolean, a: Int = 255) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(a, 255, 255, 255); textSize = size
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT; textAlign = Paint.Align.CENTER
        }
        val cx = w / 2f
        c.drawText("NetMeter", cx, 140f, paint(64f, true))
        c.drawText(period, cx, 205f, paint(38f, false, 200))
        val total = d.wifi + d.mobile
        val (v, u) = Fmt.split(total)
        c.drawText("$v $u", cx, 420f, paint(190f, true))
        c.drawText(t("Total used"), cx, 480f, paint(40f, false, 210))
        // wifi / mobile boxes
        val box = Paint(Paint.ANTI_ALIAS_FLAG); box.color = 0x26FFFFFF
        c.drawRoundRect(RectF(70f, 540f, 530f, 720f), 40f, 40f, box)
        c.drawRoundRect(RectF(550f, 540f, 1010f, 720f), 40f, 40f, box)
        c.drawText("Wi-Fi", 300f, 610f, paint(36f, false, 210)); c.drawText(Fmt.bytes(d.wifi), 300f, 690f, paint(54f, true))
        c.drawText(t("Mobile"), 780f, 610f, paint(36f, false, 210)); c.drawText(Fmt.bytes(d.mobile), 780f, 690f, paint(54f, true))
        // top networks
        val left = Paint(paint(36f, false, 220)); left.textAlign = Paint.Align.LEFT
        val leftB = Paint(paint(40f, true)); leftB.textAlign = Paint.Align.LEFT
        val right = Paint(paint(40f, true)); right.textAlign = Paint.Align.RIGHT
        var y = 800f
        c.drawText(t("Networks"), 70f, y, left); y += 62f
        d.nets.sortedByDescending { it.total }.take(3).forEach { n ->
            c.drawText(trim(n.name, 22), 70f, y, leftB); c.drawText(Fmt.bytes(n.total), 1010f, y, right); y += 62f
        }
        y += 40f
        c.drawText(t("Apps"), 70f, y, left); y += 28f
        d.apps.take(4).forEach { a ->
            y += 70f
            val ic = a.icon?.asAndroidBitmap()
            if (ic != null) c.drawBitmap(Bitmap.createScaledBitmap(ic, 56, 56, true), 70f, y - 44f, null)
            val nx = if (ic != null) 146f else 70f
            c.drawText(trim(a.name, 20), nx, y, leftB); c.drawText(Fmt.bytes(a.total), 1010f, y, right)
        }
        c.drawText(t("Designed & developed by SEIF KAMEL"), cx, h - 70f, paint(32f, false, 190))
        return bmp
    }

    private fun trim(s: String, n: Int) = if (s.length > n) s.take(n - 1) + "..." else s

    fun share(ctx: Context, d: UiData, period: String) {
        try {
            val bmp = build(ctx, d, period)
            val dir = File(ctx.cacheDir, "share"); dir.mkdirs()
            val f = File(dir, "netmeter_stats.png")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            try { ctx.getExternalFilesDir(null)?.let { f.copyTo(File(it, "netmeter_stats.png"), true) } } catch (e: Throwable) {}
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(i, t("Share stats")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Throwable) { android.util.Log.e("NetMeter", "share", e) }
    }
}

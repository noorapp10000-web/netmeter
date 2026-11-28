package com.seif.netmeter

import android.app.AppOpsManager
import android.app.Application
import android.app.PendingIntent
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.ConnectivityManager
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Process
import android.util.Log
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

const val NET_MOBILE = "mobile"
const val NET_WIFI_UNKNOWN = "wifi:?"
private const val T_MOBILE = ConnectivityManager.TYPE_MOBILE
private const val T_WIFI = ConnectivityManager.TYPE_WIFI

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        try { Lang.load(this) } catch (e: Throwable) {}
        try { BgHealth.noteStart(this) } catch (e: Throwable) {}
        try { Scheduler.setup(this) } catch (e: Throwable) {}
        Notifs.schedule(this)
        SpeedService.apply(this)
        GroupService.apply(this)
    }
}

class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "usage2.db", null, 1) {
    override fun onCreate(d: SQLiteDatabase) {
        d.execSQL("CREATE TABLE usage(ts INTEGER NOT NULL, net TEXT NOT NULL, uid INTEGER NOT NULL, rxb INTEGER NOT NULL, txb INTEGER NOT NULL)")
        d.execSQL("CREATE INDEX i_ts ON usage(ts)")
        d.execSQL("CREATE TABLE base(type INTEGER NOT NULL, uid INTEGER NOT NULL, rxb INTEGER NOT NULL, txb INTEGER NOT NULL, PRIMARY KEY(type, uid))")
    }
    override fun onUpgrade(d: SQLiteDatabase, o: Int, n: Int) {}
    companion object {
        @Volatile private var inst: Db? = null
        fun get(ctx: Context): Db = inst ?: synchronized(this) { inst ?: Db(ctx).also { inst = it } }
    }
}

object Perm {
    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (android.os.Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }
    fun hasNotif(ctx: Context) = android.os.Build.VERSION.SDK_INT < 33 ||
        ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    fun hasBattery(ctx: Context): Boolean = try { (ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(ctx.packageName) } catch (e: Throwable) { true }
    /** True when Android reports unrestricted battery, or the user confirmed they did the phone-maker steps by hand (EMUI/MIUI/ColorOS expose no way to read that switch). */
    fun batteryOk(ctx: Context): Boolean = hasBattery(ctx) || ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).getBoolean("battery_manual_ok", false)
    fun hasLocation(ctx: Context) =
        ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    /** Android also needs the phone's Location switch ON before it reveals Wi-Fi names. */
    fun locationOn(ctx: Context): Boolean = try {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
        if (android.os.Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled
        else lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER)
    } catch (e: Throwable) { true }
    fun hasBgLocation(ctx: Context) =
        ctx.checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
}

object Collector {
    private val lock = Any()

    fun collect(ctx: Context, stamp: Long? = null) {
        synchronized(lock) {
            try { doCollect(ctx.applicationContext, stamp); Notifs.checkLimits(ctx.applicationContext); AppLimits.check(ctx.applicationContext); NmWidget.update(ctx.applicationContext) } catch (e: Throwable) { Log.e("NetMeter", "collect failed", e) }
        }
    }

    private fun summary(nsm: NetworkStatsManager, type: Int, from: Long, to: Long): Map<Int, LongArray> {
        val m = HashMap<Int, LongArray>()
        val s = nsm.querySummary(type, null, from, to)
        val b = NetworkStats.Bucket()
        while (s.hasNextBucket()) {
            s.getNextBucket(b)
            val a = m.getOrPut(b.uid) { LongArray(2) }
            a[0] += b.rxBytes
            a[1] += b.txBytes
        }
        s.close()
        return m
    }

    /** Label of the Wi-Fi we're on right now ("wifi:NAME"), or null when Wi-Fi is not connected. */
    @Suppress("DEPRECATION")
    fun currentWifi(ctx: Context, p: android.content.SharedPreferences): String? {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        var info = try { wm.connectionInfo } catch (e: Throwable) { null } ?: return null
        var raw = info.ssid ?: ""
        fun isKnown(s: String) = s.isNotEmpty() && s != "<unknown ssid>" && s != "0x" && s != "unknown ssid"
        if (!isKnown(raw) && android.os.Build.VERSION.SDK_INT >= 29) {
            // second source: the active network's own Wi-Fi info
            try {
                val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                for (n in cm.allNetworks) {
                    val caps = cm.getNetworkCapabilities(n) ?: continue
                    if (!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) continue
                    val ti = caps.transportInfo as? android.net.wifi.WifiInfo ?: continue
                    if (isKnown(ti.ssid ?: "")) { raw = ti.ssid!!; info = ti; break }
                }
            } catch (e: Throwable) {}
        }
        if (info.networkId == -1 && !isKnown(raw)) {
            // some phones report -1 even while connected: only treat as disconnected when Wi-Fi really has no network
            val connected = try {
                val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true }
            } catch (e: Throwable) { false }
            if (!connected) return null
        }
        val netId = info.networkId
        if (isKnown(raw)) {
            val name = raw.removeSurrounding("\"")
            p.edit().putInt("lastNetId", netId).putString("lastSsidForId", "wifi:$name").apply()
            // the name was hidden earlier on this same connection: give that usage its real name now
            val us = p.getLong("unkSince", 0L)
            if (us > 0 && p.getInt("unkNetId", -2) == netId) {
                try { Db.get(ctx).writableDatabase.execSQL("UPDATE usage SET net=? WHERE net=? AND ts>=?", arrayOf<Any>("wifi:$name", NET_WIFI_UNKNOWN, us)) } catch (e: Throwable) {}
            }
            p.edit().remove("unkSince").remove("unkNetId").apply()
            return "wifi:$name"
        }
        if (p.getInt("lastNetId", -2) == netId) {
            p.getString("lastSsidForId", null)?.let { return it }
        }
        if (p.getInt("unkNetId", -2) != netId || p.getLong("unkSince", 0L) == 0L)
            p.edit().putInt("unkNetId", netId).putLong("unkSince", System.currentTimeMillis() - 60_000L).apply()
        return NET_WIFI_UNKNOWN
    }

    private fun loadBase(db: SQLiteDatabase, type: Int): Map<Int, LongArray> {
        val m = HashMap<Int, LongArray>()
        db.rawQuery("SELECT uid, rxb, txb FROM base WHERE type=?", arrayOf(type.toString())).use { c ->
            while (c.moveToNext()) m[c.getInt(0)] = longArrayOf(c.getLong(1), c.getLong(2))
        }
        return m
    }

    private fun saveBase(db: SQLiteDatabase, type: Int, totals: Map<Int, LongArray>) {
        db.delete("base", "type=?", arrayOf(type.toString()))
        for ((uid, t) in totals) {
            db.execSQL("INSERT OR REPLACE INTO base(type, uid, rxb, txb) VALUES(?,?,?,?)", arrayOf<Any>(type, uid, t[0], t[1]))
        }
    }

    private fun doCollect(ctx: Context, stamp: Long?) {
        if (!Perm.hasUsageAccess(ctx)) return
        val nsm = ctx.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val db = Db.get(ctx).writableDatabase
        val p = ctx.getSharedPreferences("nm", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val ts = stamp ?: now
        val wifiNow = currentWifi(ctx, p)
        val end = now + 3_600_000L
        val wifi = summary(nsm, T_WIFI, 0L, end)
        val mob = summary(nsm, T_MOBILE, 0L, end)

        db.beginTransaction()
        try {
            if (!p.getBoolean("init2", false)) {
                saveBase(db, T_WIFI, wifi)
                saveBase(db, T_MOBILE, mob)
                p.edit().putBoolean("init2", true).putLong("since", now).apply()
            } else {
                val prevWifi = p.getString("lastWifi", "")!!.ifEmpty { NET_WIFI_UNKNOWN }
                applyDelta(db, T_WIFI, wifi, prevWifi, ts)
                applyDelta(db, T_MOBILE, mob, NET_MOBILE, ts)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (wifiNow != null) p.edit().putString("lastWifi", wifiNow).apply()
        p.edit().putLong("lastCollect", now).apply()
    }

    private fun applyDelta(db: SQLiteDatabase, type: Int, totals: Map<Int, LongArray>, label: String, now: Long) {
        val base = loadBase(db, type)
        for ((uid, t) in totals) {
            val b = base[uid]
            val dr = if (b == null) t[0] else maxOf(0L, t[0] - b[0])
            val dt = if (b == null) t[1] else maxOf(0L, t[1] - b[1])
            if (dr + dt > 0) {
                db.execSQL("INSERT INTO usage(ts, net, uid, rxb, txb) VALUES(?,?,?,?,?)", arrayOf<Any>(now, label, uid, dr, dt))
            }
        }
        saveBase(db, type, totals)
    }

    /** One-time import of the last 30 days from Android's own stats (per day). Wi-Fi name is unknown for history. */
    private fun backfill(nsm: NetworkStatsManager, db: SQLiteDatabase, now: Long) {
        val cal = Calendar.getInstance()
        cal.timeInMillis = now
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        for (d in 29 downTo 0) {
            val c2 = cal.clone() as Calendar
            c2.add(Calendar.DAY_OF_YEAR, -d)
            val s = c2.timeInMillis
            val c3 = c2.clone() as Calendar
            c3.add(Calendar.DAY_OF_YEAR, 1)
            val e = minOf(c3.timeInMillis, now)
            if (e <= s) continue
            val ts = s + 3_600_000L
            for ((type, label) in listOf(T_WIFI to NET_WIFI_UNKNOWN, T_MOBILE to NET_MOBILE)) {
                try {
                    for ((uid, t) in summary(nsm, type, s, e)) {
                        if (t[0] + t[1] > 0) {
                            db.execSQL("INSERT INTO usage(ts, net, uid, rxb, txb) VALUES(?,?,?,?,?)", arrayOf<Any>(ts, label, uid, t[0], t[1]))
                        }
                    }
                } catch (ex: Throwable) { Log.e("NetMeter", "backfill", ex) }
            }
        }
    }
}

class NetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        thread {
            try { Collector.collect(context) } finally { pending.finish() }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Lang.load(context)
        Scheduler.setup(context)
        Notifs.schedule(context)
        SpeedService.apply(context)
        GroupService.apply(context)
        val pending = goAsync()
        thread {
            try { Collector.collect(context) } finally { pending.finish() }
        }
    }
}

class CollectWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        Collector.collect(applicationContext)
        return Result.success()
    }
}

object Scheduler {
    fun setup(ctx: Context) {
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val pi = PendingIntent.getBroadcast(
                ctx, 11, Intent(ctx, NetReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            cm.registerNetworkCallback(NetworkRequest.Builder().build(), pi)
        } catch (e: Throwable) { Log.e("NetMeter", "register callback", e) }
        val req = PeriodicWorkRequestBuilder<CollectWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("collect", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

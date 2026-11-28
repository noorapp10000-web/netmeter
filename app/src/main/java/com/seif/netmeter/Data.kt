package com.seif.netmeter

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone

data class NetRow(val key: String, val name: String, val isWifi: Boolean, val rx: Long, val tx: Long) {
    val total get() = rx + tx
}
data class AppRow(val uid: Int, val name: String, val icon: ImageBitmap?, val rx: Long, val tx: Long) {
    val total get() = rx + tx
}
data class DayBin(val start: Long, val label: String, val wifi: Long, val mobile: Long) {
    val total get() = wifi + mobile
}
data class UiData(
    val nets: List<NetRow> = emptyList(),
    val apps: List<AppRow> = emptyList(),
    val days: List<DayBin> = emptyList(),
    val wifi: Long = 0, val mobile: Long = 0,
    val rx: Long = 0, val tx: Long = 0,
    val trackedSince: Long = 0,
    val dayTotal: Long = 0, val monthTotal: Long = 0,
    val avg: Long = 0, val peakBytes: Long = 0, val peakLabel: String = "",
)

sealed class Period(private val key: String) {
    val label: String get() = t(key)
    object Today : Period("Today")
    object Yesterday : Period("Yesterday")
    object Week : Period("7 days")
    object Month : Period("This month")
    object Last30 : Period("30 days")
    data class Custom(val from: LocalDate, val to: LocalDate) : Period("Custom")

    /** [from, to) in millis, local time zone */
    fun range(): Pair<Long, Long> {
        val z = ZoneId.systemDefault()
        val today = LocalDate.now(z)
        val (f, t) = when (this) {
            Today -> today to today
            Yesterday -> today.minusDays(1) to today.minusDays(1)
            Week -> today.minusDays(6) to today
            Month -> today.withDayOfMonth(1) to today
            Last30 -> today.minusDays(29) to today
            is Custom -> from to to
        }
        return f.atStartOfDay(z).toInstant().toEpochMilli() to t.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
    }

    fun title(): String {
        val fmt = DateTimeFormatter.ofPattern("d MMM yyyy", Lang.locale())
        val z = ZoneId.systemDefault()
        val (a, b) = range()
        val f = java.time.Instant.ofEpochMilli(a).atZone(z).toLocalDate()
        val t = java.time.Instant.ofEpochMilli(b - 1).atZone(z).toLocalDate()
        return if (f == t) f.format(fmt) else f.format(fmt) + "  -  " + t.format(fmt)
    }
}

object Fmt {
    fun bytes(b: Long): String {
        val v = b.toDouble()
        return when {
            v < 1000 -> "$b " + t("B")
            v < 1_000_000 -> String.format(Locale.US, "%.0f ", v / 1000) + t("KB")
            v < 1_000_000_000 -> String.format(Locale.US, "%.1f ", v / 1_000_000) + t("MB")
            else -> String.format(Locale.US, "%.2f ", v / 1_000_000_000) + t("GB")
        }
    }
    /** value and unit separately for the hero number */
    fun split(b: Long): Pair<String, String> {
        val s = bytes(b)
        val i = s.lastIndexOf(' ')
        return s.substring(0, i) to s.substring(i + 1)
    }
}

object Repo {
    private val iconCache = HashMap<Int, AppRow>()

    fun netName(key: String): String = when {
        key == NET_MOBILE -> t("Mobile data")
        key == NET_WIFI_UNKNOWN -> t("Wi-Fi (unknown)")
        key.startsWith("wifi:") -> key.removePrefix("wifi:")
        else -> key
    }

    fun appLabel(ctx: Context, uid: Int): String = appInfo(ctx, uid).first

    private fun appInfo(ctx: Context, uid: Int): Pair<String, ImageBitmap?> {
        when (uid) {
            -4 -> return t("Removed apps") to null
            -5 -> return t("Hotspot and tethering") to null
            0 -> return t("Android OS (root)") to null
            1000 -> return t("Android System") to null
        }
        val cached = iconCache[uid]
        if (cached != null) return cached.name to cached.icon
        val pm = ctx.packageManager
        var name: String
        var icon: ImageBitmap? = null
        when (uid) {
            -4 -> name = t("Removed apps")
            -5 -> name = t("Hotspot and tethering")
            0 -> name = t("Android OS (root)")
            1000 -> name = t("Android System")
            else -> {
                val pk = pm.getPackagesForUid(uid)
                if (pk.isNullOrEmpty()) {
                    name = t("System service") + " ($uid)"
                } else {
                    name = pk[0]
                    try {
                        val ai = pm.getApplicationInfo(pk[0], 0)
                        name = pm.getApplicationLabel(ai).toString()
                        icon = pm.getApplicationIcon(ai).toBitmap(96, 96).asImageBitmap()
                    } catch (e: Throwable) {}
                }
            }
        }
        iconCache[uid] = AppRow(uid, name, icon, 0, 0)
        return name to icon
    }

    fun sum(ctx: Context, from: Long, to: Long): Long {
        val db = Db.get(ctx).readableDatabase
        db.rawQuery("SELECT COALESCE(SUM(rxb+txb),0) FROM usage WHERE ts>=? AND ts<?", arrayOf(from.toString(), to.toString())).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else 0L
        }
    }

    fun load(ctx: Context, from0: Long, to: Long, netKey: String?): UiData {
        val db = Db.get(ctx).readableDatabase
        val sincePref = ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).getLong("since", 0L)
        val installStart = if (sincePref > 0) java.time.Instant.ofEpochMilli(sincePref).atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() else 0L
        val from = maxOf(from0, installStart)
        val args = arrayOf(from.toString(), to.toString())
        val nets = ArrayList<NetRow>()
        db.rawQuery("SELECT net, SUM(rxb), SUM(txb) FROM usage WHERE ts>=? AND ts<? GROUP BY net", args).use { c ->
            while (c.moveToNext()) {
                val k = c.getString(0)
                nets.add(NetRow(k, netName(k), k != NET_MOBILE, c.getLong(1), c.getLong(2)))
            }
        }
        nets.sortByDescending { it.total }

        val netFilter = if (netKey != null) " AND net=?" else ""
        val aArgs = if (netKey != null) args + netKey else args
        val apps = ArrayList<AppRow>()
        db.rawQuery("SELECT uid, SUM(rxb), SUM(txb) FROM usage WHERE ts>=? AND ts<?$netFilter GROUP BY uid", aArgs).use { c ->
            while (c.moveToNext()) {
                val uid = c.getInt(0)
                val (n, ic) = appInfo(ctx, uid)
                apps.add(AppRow(uid, n, ic, c.getLong(1), c.getLong(2)))
            }
        }
        // merge rows that share a display name (e.g. several system uids)
        val merged = apps.groupBy { it.name }.map { (_, l) ->
            AppRow(l[0].uid, l[0].name, l[0].icon, l.sumOf { it.rx }, l.sumOf { it.tx })
        }.sortedByDescending { it.total }

        // days
        val off = TimeZone.getDefault().getOffset(to - 1).toLong()
        val perDay = HashMap<Long, LongArray>()
        db.rawQuery(
            "SELECT (ts + $off) / 86400000, net=?, SUM(rxb+txb) FROM usage WHERE ts>=? AND ts<?$netFilter GROUP BY 1, 2",
            arrayOf(NET_MOBILE, from.toString(), to.toString()) + (if (netKey != null) arrayOf(netKey) else emptyArray())
        ).use { c ->
            while (c.moveToNext()) {
                val a = perDay.getOrPut(c.getLong(0)) { LongArray(2) }
                if (c.getInt(1) == 1) a[1] += c.getLong(2) else a[0] += c.getLong(2)
            }
        }
        val firstDay = (from + off) / 86400000
        val lastDay = (to - 1 + off) / 86400000
        val n = (lastDay - firstDay + 1).toInt()
        val step = if (n > 45) Math.ceil(n / 45.0).toInt() else 1
        val bins = ArrayList<DayBin>()
        var d = firstDay
        val f1 = DateTimeFormatter.ofPattern("d MMM", Lang.locale())
        while (d <= lastDay) {
            var w = 0L; var m = 0L
            for (i in 0 until step) {
                perDay[d + i]?.let { w += it[0]; m += it[1] }
            }
            val ld = LocalDate.ofEpochDay(d)
            val lab = if (step == 1) ld.format(f1) else ld.format(f1) + "+" + step + t("d")
            bins.add(DayBin(d * 86400000 - off, lab, w, m))
            d += step
        }
        val w = nets.filter { it.isWifi && (netKey == null || it.key == netKey) }.sumOf { it.total }
        val m = nets.filter { !it.isWifi && (netKey == null || it.key == netKey) }.sumOf { it.total }
        val shown = if (netKey == null) nets else nets.filter { it.key == netKey }
        val since = ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).getLong("since", 0)
        val nowMs = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val todayStart = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val monthStart = LocalDate.now(zone).withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val dayTotal = sum(ctx, maxOf(todayStart, installStart), nowMs + 1)
        val monthTotal = sum(ctx, maxOf(monthStart, installStart), nowMs + 1)
        val spanDays = Math.max(1L, Math.ceil((minOf(to, nowMs) - from).coerceAtLeast(1L) / 86400000.0).toLong())
        val peak = bins.maxByOrNull { it.total }
        return UiData(
            nets, merged, bins, w, m, shown.sumOf { it.rx }, shown.sumOf { it.tx }, since,
            dayTotal, monthTotal, (w + m) / spanDays, peak?.total ?: 0L, peak?.label ?: "",
        )
    }
}

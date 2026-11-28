package com.seif.netmeter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

/** Compose reads this to know when group data changed. */
object GroupBus {
    var tick by mutableIntStateOf(0)
    fun bump() { tick++ }
}

/* ------------------------- SQLite store ------------------------- */
class GroupSql private constructor(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "groups.db", null, 2), GStore {
    override fun onCreate(d: SQLiteDatabase) {
        d.execSQL("CREATE TABLE grp(gid TEXT PRIMARY KEY, role TEXT, ssid TEXT, adminId TEXT, adminName TEXT, adminHost TEXT, adminPort INTEGER, key TEXT, createdTs INTEGER, joinedTs INTEGER, lastSyncTs INTEGER, lastError TEXT, pendingReport INTEGER, ext TEXT DEFAULT '')")
        d.execSQL("CREATE TABLE mem(gid TEXT, id TEXT, name TEXT, installTs INTEGER, joinedTs INTEGER, status TEXT, lastContact INTEGER, lastReportTs INTEGER, host TEXT, port INTEGER, key TEXT, probe TEXT, pendingSync INTEGER, leftTs INTEGER, PRIMARY KEY(gid,id))")
        d.execSQL("CREATE TABLE day(gid TEXT, mid TEXT, date TEXT, bytes INTEGER, PRIMARY KEY(gid,mid,date))")
        d.execSQL("CREATE TABLE inv(gid TEXT, tid TEXT, token TEXT, exp INTEGER, used INTEGER, PRIMARY KEY(gid,tid))")
    }
    override fun onUpgrade(d: SQLiteDatabase, o: Int, n: Int) { if (o < 2) d.execSQL("ALTER TABLE grp ADD COLUMN ext TEXT DEFAULT ''") }

    private fun gOf(c: android.database.Cursor) = GGroup(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5),
        c.getInt(6), c.getString(7), c.getLong(8), c.getLong(9), c.getLong(10), c.getString(11) ?: "", c.getInt(12) == 1, c.getString(13) ?: "")
    private val gCols = "gid,role,ssid,adminId,adminName,adminHost,adminPort,key,createdTs,joinedTs,lastSyncTs,lastError,pendingReport,ext"
    private fun mOf(c: android.database.Cursor) = GMember(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), c.getLong(4), c.getString(5),
        c.getLong(6), c.getLong(7), c.getString(8) ?: "", c.getInt(9), c.getString(10), c.getString(11) ?: "", c.getInt(12) == 1, c.getLong(13))
    private val mCols = "gid,id,name,installTs,joinedTs,status,lastContact,lastReportTs,host,port,key,probe,pendingSync,leftTs"

    @Synchronized override fun groups(): List<GGroup> = readableDatabase.rawQuery("SELECT $gCols FROM grp ORDER BY createdTs", null).use { c -> val l = ArrayList<GGroup>(); while (c.moveToNext()) l.add(gOf(c)); l }
    @Synchronized override fun group(gid: String): GGroup? = readableDatabase.rawQuery("SELECT $gCols FROM grp WHERE gid=?", arrayOf(gid)).use { c -> if (c.moveToFirst()) gOf(c) else null }
    @Synchronized override fun putGroup(g: GGroup) {
        val v = ContentValues().apply {
            put("gid", g.gid); put("role", g.role); put("ssid", g.ssid); put("adminId", g.adminId); put("adminName", g.adminName); put("adminHost", g.adminHost)
            put("adminPort", g.adminPort); put("key", g.keyB64); put("createdTs", g.createdTs); put("joinedTs", g.joinedTs); put("lastSyncTs", g.lastSyncTs)
            put("lastError", g.lastError); put("pendingReport", if (g.pendingReport) 1 else 0); put("ext", g.ext)
        }
        writableDatabase.insertWithOnConflict("grp", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }
    @Synchronized override fun deleteGroup(gid: String) {
        val d = writableDatabase
        d.delete("grp", "gid=?", arrayOf(gid)); d.delete("mem", "gid=?", arrayOf(gid)); d.delete("day", "gid=?", arrayOf(gid)); d.delete("inv", "gid=?", arrayOf(gid))
    }
    @Synchronized override fun clearRoster(gid: String) {
        val d = writableDatabase
        d.delete("mem", "gid=?", arrayOf(gid)); d.delete("day", "gid=?", arrayOf(gid))
    }
    @Synchronized override fun members(gid: String): List<GMember> = readableDatabase.rawQuery("SELECT $mCols FROM mem WHERE gid=? ORDER BY joinedTs", arrayOf(gid)).use { c -> val l = ArrayList<GMember>(); while (c.moveToNext()) l.add(mOf(c)); l }
    @Synchronized override fun member(gid: String, id: String): GMember? = readableDatabase.rawQuery("SELECT $mCols FROM mem WHERE gid=? AND id=?", arrayOf(gid, id)).use { c -> if (c.moveToFirst()) mOf(c) else null }
    @Synchronized override fun putMember(m: GMember) {
        val v = ContentValues().apply {
            put("gid", m.gid); put("id", m.id); put("name", m.name); put("installTs", m.installTs); put("joinedTs", m.joinedTs); put("status", m.status)
            put("lastContact", m.lastContact); put("lastReportTs", m.lastReportTs); put("host", m.host); put("port", m.port); put("key", m.keyB64)
            put("probe", m.probe); put("pendingSync", if (m.pendingSync) 1 else 0); put("leftTs", m.leftTs)
        }
        writableDatabase.insertWithOnConflict("mem", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }
    @Synchronized override fun days(gid: String, memberId: String): List<GDay> =
        readableDatabase.rawQuery("SELECT date,bytes FROM day WHERE gid=? AND mid=? ORDER BY date", arrayOf(gid, memberId)).use { c -> val l = ArrayList<GDay>(); while (c.moveToNext()) l.add(GDay(c.getString(0), c.getLong(1))); l }
    @Synchronized override fun upsertDays(gid: String, memberId: String, days: List<GDay>) {
        val d = writableDatabase
        d.beginTransaction()
        try {
            for (x in days) d.execSQL("INSERT OR REPLACE INTO day(gid,mid,date,bytes) VALUES(?,?,?,?)", arrayOf<Any>(gid, memberId, x.date, x.bytes))
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
    }
    @Synchronized override fun putInvite(i: GPendingInvite) {
        val d = writableDatabase
        d.delete("inv", "exp<?", arrayOf((System.currentTimeMillis() - 86_400_000L).toString()))
        d.execSQL("INSERT OR REPLACE INTO inv(gid,tid,token,exp,used) VALUES(?,?,?,?,?)", arrayOf<Any>(i.gid, i.tid, i.token, i.exp, if (i.used) 1 else 0))
    }
    @Synchronized override fun invite(gid: String, tid: String): GPendingInvite? =
        readableDatabase.rawQuery("SELECT gid,tid,token,exp,used FROM inv WHERE gid=? AND tid=?", arrayOf(gid, tid)).use { c -> if (c.moveToFirst()) GPendingInvite(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), c.getInt(4) == 1) else null }

    companion object {
        @Volatile private var inst: GroupSql? = null
        fun get(ctx: Context): GroupSql = inst ?: synchronized(this) { inst ?: GroupSql(ctx.applicationContext).also { inst = it } }
    }
}

/* ------------------------- phone environment ------------------------- */
class AndroidGEnv(private val ctx: Context) : GEnv {
    private val p get() = ctx.getSharedPreferences("nm", Context.MODE_PRIVATE)
    override fun now() = System.currentTimeMillis()
    override fun self(): GSelf {
        var id = p.getString("dev_id", null)
        if (id == null) { id = GCx.newId(); p.edit().putString("dev_id", id).apply() }
        val install = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).firstInstallTime } catch (e: Throwable) { p.getLong("since", now()) }
        return GSelf(id, p.getString("dev_name", "")?.trim() ?: "", install)
    }
    override fun ssid(): String? {
        val l = Collector.currentWifi(ctx, p) ?: return null
        if (!l.startsWith("wifi:") || l == NET_WIFI_UNKNOWN) return null
        return l.removePrefix("wifi:")
    }
    @Suppress("DEPRECATION")
    override fun localHost(): String? {
        return try {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val ip = wm.connectionInfo.ipAddress
            if (ip == 0) null else "${ip and 0xff}.${(ip shr 8) and 0xff}.${(ip shr 16) and 0xff}.${(ip shr 24) and 0xff}"
        } catch (e: Throwable) { null }
    }
    override fun days(ssid: String, sinceTs: Long): List<GDay> {
        val z = ZoneId.systemDefault()
        val m = java.util.TreeMap<String, Long>()
        Db.get(ctx).readableDatabase.rawQuery("SELECT ts, SUM(rxb+txb) FROM usage WHERE net=? AND ts>=? GROUP BY ts", arrayOf("wifi:$ssid", sinceTs.toString())).use { c ->
            while (c.moveToNext()) {
                val d = Instant.ofEpochMilli(c.getLong(0)).atZone(z).toLocalDate().toString()
                m[d] = (m[d] ?: 0L) + c.getLong(1)
            }
        }
        return m.map { GDay(it.key, it.value) }
    }
    override fun discover(ssid: String): JSONObject? {
        val me = localHost() ?: return null
        return GScan.findGroup(me.substringBeforeLast('.') + ".", GroupManager.PORT, ssid, 350, me)
    }
    override fun findHost(g: GGroup): String? {
        val me = localHost() ?: return null
        val prefix = me.substringBeforeLast('.') + "."
        return GScan.find(prefix, g.adminPort, g.gid, 350, me)
    }
    override fun event(e: GEvent) = GroupNotify.handle(ctx, e)

    /** Hidden successor copy: AES-GCM with a key that lives in the Android Keystore (cannot be exported). If a weak phone's keystore fails, an app-private random key is used instead. */
    private fun vaultKey(): javax.crypto.SecretKey? = try {
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore"); ks.load(null)
        (ks.getKey("nm_vault_v1", null) as? javax.crypto.SecretKey) ?: run {
            val kg = javax.crypto.KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            kg.init(android.security.keystore.KeyGenParameterSpec.Builder("nm_vault_v1", android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            kg.generateKey()
        }
    } catch (e: Throwable) { null }
    private fun softKey(): javax.crypto.SecretKey {
        var k = p.getString("vault_soft", null)
        if (k == null) { k = GCx.b64(GCx.rand(32)); p.edit().putString("vault_soft", k).apply() }
        return javax.crypto.spec.SecretKeySpec(GCx.unb64(k), "AES")
    }
    override fun vaultSeal(b: ByteArray): ByteArray {
        val hw = vaultKey()
        try {
            if (hw != null) {
                val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding"); c.init(javax.crypto.Cipher.ENCRYPT_MODE, hw)
                return byteArrayOf(1) + c.iv + c.doFinal(b)
            }
        } catch (e: Throwable) { android.util.Log.e("NetMeter", "vault hw seal", e) }
        val iv = GCx.rand(12)
        val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding"); c.init(javax.crypto.Cipher.ENCRYPT_MODE, softKey(), javax.crypto.spec.GCMParameterSpec(128, iv))
        return byteArrayOf(2) + iv + c.doFinal(b)
    }
    override fun vaultOpen(b: ByteArray): ByteArray? {
        return try {
            val iv = b.copyOfRange(1, 13); val ct = b.copyOfRange(13, b.size)
            val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            if (b[0].toInt() == 1) {
                val k = vaultKey() ?: return null
                c.init(javax.crypto.Cipher.DECRYPT_MODE, k, javax.crypto.spec.GCMParameterSpec(128, iv))
            } else c.init(javax.crypto.Cipher.DECRYPT_MODE, softKey(), javax.crypto.spec.GCMParameterSpec(128, iv))
            c.doFinal(ct)
        } catch (e: Throwable) { null }
    }
}

/* ------------------------- notifications ------------------------- */
object GroupNotify {
    const val CH = "group_events"
    private var nid = 6000
    private fun post(ctx: Context, title: String, text: String) {
        try {
            if (!Perm.hasNotif(ctx)) return
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CH, t("Group"), NotificationManager.IMPORTANCE_DEFAULT))
            val pi = PendingIntent.getActivity(ctx, 33, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("tab", 3),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(pi).build()
            nm.notify(nid++, n)
        } catch (e: Throwable) { android.util.Log.e("NetMeter", "group notif", e) }
    }
    fun handle(ctx: Context, e: GEvent) {
        Lang.load(ctx)
        GroupBus.bump()
        when (e) {
            is GEvent.Joined -> post(ctx, t("New member"), e.member.name + " " + t("joined your group"))
            is GEvent.Left -> post(ctx, t("Member left"), e.member.name + " " + t("left the group"))
            is GEvent.Revoked -> post(ctx, t("Removed from group"), String.format(Lang.locale(), t("%s removed you from the group"), e.adminName))
            is GEvent.SyncAsked -> {
                if (e.fromAdmin) {
                    post(ctx, t("Sync requested"), String.format(Lang.locale(), t("%s asked you to sync. Syncing now."), e.fromName))
                    GroupManager.syncSoon(ctx)
                } else post(ctx, t("Sync now"), String.format(Lang.locale(), t("%s pressed Sync now"), e.fromName))
            }
            is GEvent.AdminChanged -> if (e.me) post(ctx, t("You are now the admin"), t("The previous admin removed the app or left, so you took over with all the group data. Members are being told."))
                else post(ctx, t("Admin changed"), String.format(Lang.locale(), t("%s is now the admin of your group."), e.adminName))
            is GEvent.Superseded -> post(ctx, t("Admin changed"), String.format(Lang.locale(), t("%s took over as admin of your group, so you are no longer the admin."), e.adminName))
            is GEvent.Reported -> {}
        }
    }
}

/* ------------------------- manager + service ------------------------- */
object GroupManager {
    const val PORT = 47831
    @Volatile private var inited = false
    private lateinit var appCtx: Context
    lateinit var engine: GEngine
    lateinit var store: GroupSql
    lateinit var env: AndroidGEnv
    private val server by lazy { GServer(engine) }
    @Volatile private var ticking = false

    @Synchronized fun init(ctx: Context) {
        if (inited) return
        appCtx = ctx.applicationContext
        store = GroupSql.get(appCtx); env = AndroidGEnv(appCtx); engine = GEngine(store, env)
        GNet.factory = {
            val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val wifi = cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true }
            wifi?.socketFactory?.createSocket() ?: java.net.Socket()
        }
        inited = true
    }
    @Synchronized fun startServer(ctx: Context) { init(ctx); if (engine.port == 0) server.start(PORT) }

    fun hasGroups(ctx: Context): Boolean { init(ctx); return store.groups().isNotEmpty() }

    fun heartbeat(ctx: Context) = ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).edit().putLong("grp_alive", System.currentTimeMillis()).apply()

    /** One pass: report if due, deliver pending leave/sync, probe silent members. Safe to call from any thread. */
    fun tick(ctx: Context, force: Boolean = false) {
        init(ctx)
        if (ticking) return
        ticking = true
        try {
            heartbeat(ctx)
            val ssid = env.ssid()
            val now = System.currentTimeMillis()
            for (g in store.groups()) {
                if (ssid == null || ssid != g.ssid) continue
                try {
                    when (g.role) {
                        "member" -> if (force || g.pendingReport || now - g.lastSyncTs > 90_000L) { Collector.collect(appCtx); engine.memberReport(g.gid, false) }
                        "left" -> engine.retryLeave(g.gid)
                        "admin" -> engine.adminProbe(g.gid)
                    }
                } catch (e: Throwable) { android.util.Log.e("NetMeter", "group tick", e) }
            }
            GroupBus.bump()
        } finally { ticking = false }
    }

    fun syncSoon(ctx: Context) { Thread { try { tick(ctx, true) } catch (e: Throwable) {} }.start() }
}

class GroupService : Service() {
    private var cb: ConnectivityManager.NetworkCallback? = null
    @Volatile private var run = false
    override fun onBind(i: Intent?): IBinder? = null

    private fun notif(): Notification {
        val pi = PendingIntent.getActivity(this, 34, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("tab", 3),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CH).setSmallIcon(R.drawable.ic_notif).setContentTitle(t("Group sync is on"))
            .setContentText(t("Keeps your shared-network groups up to date")).setOngoing(true).setSilent(true).setShowWhen(false).setContentIntent(pi).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Lang.load(this)
        GroupManager.init(this)
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, t("Group sync"), NotificationManager.IMPORTANCE_MIN))
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NID, notif(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(NID, notif())
        } catch (e: Throwable) { android.util.Log.e("NetMeter", "group fgs", e); stopSelf(); return START_NOT_STICKY }
        GroupManager.startServer(this)
        if (!run) {
            run = true
            try {
                val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
                val c = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) { Thread { try { Thread.sleep(2500); GroupManager.tick(applicationContext, true) } catch (e: Throwable) {} }.start() }
                }
                cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI).build(), c)
                cb = c
            } catch (e: Throwable) { android.util.Log.e("NetMeter", "group cb", e) }
            Thread {
                while (run) {
                    try { GroupManager.tick(applicationContext) } catch (e: Throwable) {}
                    try { Thread.sleep(30_000) } catch (e: InterruptedException) { break }
                    if (!GroupManager.hasGroups(applicationContext)) { stopSelf(); break }
                }
            }.also { it.isDaemon = true }.start()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        run = false
        try { cb?.let { (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) } } catch (e: Throwable) {}
        super.onDestroy()
    }

    companion object {
        const val CH = "group_fg"; const val NID = 42
        fun apply(ctx: Context) {
            try {
                GroupManager.init(ctx)
                if (GroupManager.hasGroups(ctx)) ctx.startForegroundService(Intent(ctx, GroupService::class.java))
            } catch (e: Throwable) { android.util.Log.e("NetMeter", "group svc", e) }
        }
    }
}

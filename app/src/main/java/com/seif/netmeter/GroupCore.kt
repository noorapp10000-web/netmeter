package com.seif.netmeter

import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDate
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/* =====================================================================================
 *  Shared-network groups, LAN only, no server.
 *  This file has NO Android imports so the same code runs in JVM unit tests.
 * ===================================================================================== */

object GCx {
    private val rnd = SecureRandom()
    fun rand(n: Int): ByteArray = ByteArray(n).also { rnd.nextBytes(it) }
    fun b64(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    fun unb64(s: String): ByteArray = Base64.getUrlDecoder().decode(s)
    fun hmac(key: ByteArray, msg: String): ByteArray {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(key, "HmacSHA256"))
        return m.doFinal(msg.toByteArray(Charsets.UTF_8))
    }
    fun eq(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)
    private fun encKey(k: ByteArray) = hmac(k, "enc")
    fun seal(key: ByteArray, aad: String, plain: ByteArray): Pair<String, String> {
        val iv = rand(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(encKey(key), "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(aad.toByteArray(Charsets.UTF_8))
        return b64(iv) to b64(c.doFinal(plain))
    }
    fun open(key: ByteArray, aad: String, iv: String, ct: String): ByteArray? = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(encKey(key), "AES"), GCMParameterSpec(128, unb64(iv)))
        c.updateAAD(aad.toByteArray(Charsets.UTF_8))
        c.doFinal(unb64(ct))
    } catch (e: Throwable) { null }
    fun newId(): String = b64(rand(12))
}

data class GSelf(val id: String, val name: String, val installTs: Long)

data class GInvite(val gid: String, val token: String, val host: String, val port: Int, val ssid: String,
                   val adminName: String, val adminId: String, val exp: Long) {
    fun encode(): String {
        val o = JSONObject().put("g", gid).put("k", token).put("h", host).put("p", port).put("s", ssid)
            .put("n", adminName).put("a", adminId).put("e", exp)
        return "nmg1." + GCx.b64(o.toString().toByteArray(Charsets.UTF_8))
    }
    companion object {
        /** Public id of the token. The token itself never goes on the wire. */
        fun tid(token: String): String = GCx.b64(GCx.hmac(GCx.unb64(token), "tid").copyOf(12))
        fun decode(raw: String): GInvite? = try {
            var s = raw.trim()
            val q = s.indexOf("c=")
            if (s.startsWith("netmeter://") && q >= 0) s = s.substring(q + 2).substringBefore('&')
            if (!s.startsWith("nmg1.")) null else {
                val o = JSONObject(String(GCx.unb64(s.removePrefix("nmg1.")), Charsets.UTF_8))
                val inv = GInvite(o.getString("g"), o.getString("k"), o.getString("h"), o.getInt("p"), o.getString("s"),
                    o.getString("n"), o.getString("a"), o.getLong("e"))
                if (inv.gid.isEmpty() || inv.token.length < 16 || inv.port !in 1..65535 || inv.ssid.isEmpty()) null else inv
            }
        } catch (e: Throwable) { null }
    }
}

/** role: "admin", "member", or "left" (tombstone so the leave notice can still be delivered). */
data class GGroup(
    val gid: String, val role: String, val ssid: String, val adminId: String, val adminName: String,
    val adminHost: String, val adminPort: Int, val keyB64: String, val createdTs: Long, val joinedTs: Long,
    val lastSyncTs: Long = 0, val lastError: String = "", val pendingReport: Boolean = false,
    /** JSON: ep (admin epoch), rank (successor rank 1..3), snap (roster+keys for successors), un/fails/ng/ngn (admin-down counters). */
    val ext: String = "",
)

object GX {
    fun o(g: GGroup): JSONObject = try { JSONObject(if (g.ext.isEmpty()) "{}" else g.ext) } catch (e: Throwable) { JSONObject() }
    fun epoch(g: GGroup) = o(g).optInt("ep", 1)
    fun edit(g: GGroup, f: (JSONObject) -> Unit): GGroup { val x = o(g); f(x); return g.copy(ext = x.toString()) }
    fun sub(h: String) = h.substringBeforeLast('.', "")
}

/** status: active, left, revoked. probe: "", ok, refused, timeout. */
/** probe also takes the value "ann": a new admin still has to tell this member. */
data class GMember(
    val gid: String, val id: String, val name: String, val installTs: Long, val joinedTs: Long,
    val status: String, val lastContact: Long, val lastReportTs: Long, val host: String, val port: Int,
    val keyB64: String, val probe: String = "", val pendingSync: Boolean = false, val leftTs: Long = 0,
)

data class GDay(val date: String, val bytes: Long)
/** A group that already lives on a Wi-Fi: who runs it, and whether it is on this phone. */
data class GExisting(val gid: String, val adminName: String, val local: Boolean, val mine: Boolean)
data class GPendingInvite(val gid: String, val tid: String, val token: String, val exp: Long, val used: Boolean)

interface GStore {
    fun groups(): List<GGroup>
    fun group(gid: String): GGroup?
    fun putGroup(g: GGroup)
    fun deleteGroup(gid: String)
    fun members(gid: String): List<GMember>
    fun member(gid: String, id: String): GMember?
    fun putMember(m: GMember)
    fun days(gid: String, memberId: String): List<GDay>
    fun upsertDays(gid: String, memberId: String, days: List<GDay>)
    fun putInvite(i: GPendingInvite)
    fun invite(gid: String, tid: String): GPendingInvite?
    /** Drop the stored roster and days of a group (used by members before storing a fresh board). */
    fun clearRoster(gid: String)
}

class GMemStore : GStore {
    private val g = LinkedHashMap<String, GGroup>()
    private val m = LinkedHashMap<String, GMember>()
    private val d = HashMap<String, LinkedHashMap<String, Long>>()
    private val inv = HashMap<String, GPendingInvite>()
    @Synchronized override fun groups() = g.values.toList()
    @Synchronized override fun group(gid: String) = g[gid]
    @Synchronized override fun putGroup(x: GGroup) { g[x.gid] = x }
    @Synchronized override fun deleteGroup(gid: String) {
        g.remove(gid); m.keys.removeAll { it.startsWith("$gid|") }; d.keys.removeAll { it.startsWith("$gid|") }; inv.keys.removeAll { it.startsWith("$gid|") }
    }
    @Synchronized override fun clearRoster(gid: String) {
        m.keys.removeAll { it.startsWith("$gid|") }; d.keys.removeAll { it.startsWith("$gid|") }
    }
    @Synchronized override fun members(gid: String) = m.values.filter { it.gid == gid }
    @Synchronized override fun member(gid: String, id: String) = m["$gid|$id"]
    @Synchronized override fun putMember(x: GMember) { m["${x.gid}|${x.id}"] = x }
    @Synchronized override fun days(gid: String, memberId: String) = (d["$gid|$memberId"] ?: emptyMap<String, Long>()).map { GDay(it.key, it.value) }.sortedBy { it.date }
    @Synchronized override fun upsertDays(gid: String, memberId: String, days: List<GDay>) {
        val map = d.getOrPut("$gid|$memberId") { LinkedHashMap() }
        for (x in days) map[x.date] = x.bytes
    }
    @Synchronized override fun putInvite(i: GPendingInvite) { inv["${i.gid}|${i.tid}"] = i }
    @Synchronized override fun invite(gid: String, tid: String) = inv["$gid|$tid"]
}

/** What the engine needs from the phone. */
interface GEnv {
    fun now(): Long
    fun self(): GSelf
    /** SSID of the Wi-Fi we are on, null when not on Wi-Fi. */
    fun ssid(): String?
    /** This phone's IPv4 address on the Wi-Fi, null when none. */
    fun localHost(): String?
    /** Per-day totals (local dates) for the given Wi-Fi name since the given time. */
    fun days(ssid: String, sinceTs: Long): List<GDay>
    /** Try to find the admin again after its address changed; returns host or null. */
    fun findHost(g: GGroup): String?
    fun event(e: GEvent)
    /** Look for a group hosted by someone else on this Wi-Fi (admin or member phone answers). Default: none. */
    fun discover(ssid: String): JSONObject? = null
    /** Encrypt bytes for storage on this phone only (hidden successor copy). Default: identity, for tests. */
    fun vaultSeal(b: ByteArray): ByteArray = b
    fun vaultOpen(b: ByteArray): ByteArray? = b
}

sealed class GEvent {
    data class Joined(val gid: String, val member: GMember) : GEvent()
    data class Left(val gid: String, val member: GMember) : GEvent()
    data class SyncAsked(val gid: String, val fromName: String, val fromAdmin: Boolean) : GEvent()
    data class Revoked(val gid: String, val adminName: String) : GEvent()
    data class Reported(val gid: String, val member: GMember) : GEvent()
    data class AdminChanged(val gid: String, val adminName: String, val me: Boolean) : GEvent()
    data class Superseded(val gid: String, val adminName: String) : GEvent()
}

enum class GRes { GROUP_EXISTS, OK, NOT_ON_NETWORK, TIMEOUT, REFUSED, AUTH, EXPIRED, BAD_INVITE, NO_GROUP, REVOKED, PROTOCOL, NO_ADDRESS, TOOK_OVER, SUPERSEDED }

/** Socket factory hook: on Android it pins sockets to the Wi-Fi network even when mobile data is the default route. */
object GNet {
    @Volatile var factory: (() -> Socket)? = null
    fun socket(): Socket = try { factory?.invoke() } catch (e: Throwable) { null } ?: Socket()
}

class GEngine(val store: GStore, val env: GEnv, var port: Int = 0) {
    companion object {
        const val SKEW_MS = 10 * 60_000L
        const val INVITE_TTL_MS = 10 * 60_000L
        const val MAX_FRAME = 4 * 1024 * 1024
        const val VAULT_MIN_MS = 60_000L
        const val CONNECT_MS = 2500
        const val IO_MS = 6000
        const val STALE_MS = 45 * 60_000L
        const val PV = 2
        const val MAX_SUCC = 3
        const val TAKEOVER_MS = 72 * 3_600_000L
        const val TAKEOVER_STEP_MS = 12 * 3_600_000L
        const val NOGROUP_STEP_MS = 10 * 60_000L
        const val MIN_FAILS = 6
        fun classify(e: Throwable): GRes = when (e) {
            is java.net.ConnectException -> if ((e.message ?: "").contains("refused", true)) GRes.REFUSED else GRes.TIMEOUT
            is SocketTimeoutException -> GRes.TIMEOUT
            else -> GRes.TIMEOUT
        }
    }

    private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private fun lockFor(gid: String): Any = locks.getOrPut(gid) { Any() }

    private val seen = object : LinkedHashMap<String, Long>(256, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Long>?) = size > 2000
    }

    private fun fresh(gid: String, nonce: String, ts: Long): Boolean {
        if (Math.abs(env.now() - ts) > SKEW_MS) return false
        synchronized(seen) {
            val k = "$gid|$nonce"
            if (seen.containsKey(k)) return false
            seen[k] = ts
        }
        return true
    }

    /* ---------------- wire ---------------- */

    private fun frameOut(o: DataOutputStream, b: ByteArray) { o.writeInt(b.size); o.write(b); o.flush() }
    private fun frameIn(i: DataInputStream): ByteArray {
        val n = i.readInt()
        if (n < 0 || n > MAX_FRAME) throw java.io.IOException("frame size")
        val b = ByteArray(n); i.readFully(b); return b
    }

    private fun call(host: String, p: Int, req: JSONObject): JSONObject {
        GNet.socket().use { s ->
            s.connect(InetSocketAddress(host, p), CONNECT_MS)
            s.soTimeout = IO_MS
            val o = DataOutputStream(s.getOutputStream()); val i = DataInputStream(s.getInputStream())
            frameOut(o, req.toString().toByteArray(Charsets.UTF_8))
            return JSONObject(String(frameIn(i), Charsets.UTF_8))
        }
    }

    private fun sealed(key: ByteArray, gid: String, mid: String, body: JSONObject): JSONObject {
        body.put("ts", env.now()).put("n", GCx.b64(GCx.rand(12))).put("pv", PV)
        val (iv, ct) = GCx.seal(key, "$gid|$mid", body.toString().toByteArray(Charsets.UTF_8))
        return JSONObject().put("t", "m").put("gid", gid).put("mid", mid).put("iv", iv).put("ct", ct)
    }

    private fun opened(key: ByteArray, gid: String, mid: String, env2: JSONObject): JSONObject? {
        val pt = GCx.open(key, "$gid|$mid", env2.optString("iv"), env2.optString("ct")) ?: return null
        return try { JSONObject(String(pt, Charsets.UTF_8)) } catch (e: Throwable) { null }
    }

    /* ---------------- server side ---------------- */

    fun handle(raw: ByteArray, remoteHost: String): ByteArray {
        val r = try {
            val req = JSONObject(String(raw, Charsets.UTF_8))
            when (req.optString("t")) {
                "hello" -> hello(req)
                "who" -> who(req)
                "join" -> join(req, remoteHost)
                "m" -> message(req, remoteHost)
                else -> JSONObject().put("ok", false).put("err", "bad")
            }
        } catch (e: Throwable) { JSONObject().put("ok", false).put("err", "bad") }
        return r.toString().toByteArray(Charsets.UTF_8)
    }

    private fun hello(req: JSONObject): JSONObject {
        val g = store.group(req.optString("gid"))
        return if (g != null && (g.role == "admin" || g.role == "member")) JSONObject().put("ok", true).put("role", g.role).put("ep", GX.epoch(g)) else JSONObject().put("ok", false).put("err", "nogroup")
    }

    /** Anyone on the Wi-Fi may ask whether a group lives here. Only the admin's name is revealed. */
    private fun who(req: JSONObject): JSONObject {
        val ssid = req.optString("ssid")
        val g = localGroupFor(ssid) ?: return JSONObject().put("ok", false).put("err", "nogroup")
        if (env.ssid() != ssid) return JSONObject().put("ok", false).put("err", "nogroup")
        return JSONObject().put("ok", true).put("gid", g.gid).put("aname", if (g.role == "admin") env.self().name else g.adminName)
    }

    fun localGroupFor(ssid: String): GGroup? = store.groups().firstOrNull { it.ssid == ssid && (it.role == "admin" || it.role == "member") }

    /** One group per Wi-Fi: is there already one, on this phone or on another phone on the network? */
    fun findExisting(ssid: String): GExisting? {
        localGroupFor(ssid)?.let { return GExisting(it.gid, if (it.role == "admin") env.self().name else it.adminName, true, it.role == "admin") }
        val r = try { env.discover(ssid) } catch (e: Throwable) { null } ?: return null
        return GExisting(r.optString("gid"), r.optString("aname"), false, false)
    }

    private fun join(req: JSONObject, remote: String): JSONObject {
        val gid = req.optString("gid")
        val g = store.group(gid)
        if (g == null || g.role != "admin") return JSONObject().put("ok", false).put("err", "nogroup")
        // only accept joins while we are really on the group's network
        if (env.ssid() != g.ssid) return JSONObject().put("ok", false).put("err", "offnet")
        val mid = req.optString("mid"); val name = req.optString("name").trim().take(40)
        val install = req.optLong("install"); val ts = req.optLong("ts"); val n = req.optString("n")
        if (mid.isEmpty() || name.isEmpty() || mid.length > 40) return JSONObject().put("ok", false).put("err", "bad")
        val tokId = req.optString("tid")
        val inv = store.invite(gid, tokId) ?: return JSONObject().put("ok", false).put("err", "badinvite")
        if (inv.used) return JSONObject().put("ok", false).put("err", "used")
        if (env.now() > inv.exp) return JSONObject().put("ok", false).put("err", "expired")
        val tk = try { GCx.unb64(inv.token) } catch (e: Throwable) { return JSONObject().put("ok", false).put("err", "badinvite") }
        val expect = GCx.hmac(tk, "join|$gid|$mid|$name|$install|$ts|$n")
        val got = try { GCx.unb64(req.optString("proof")) } catch (e: Throwable) { ByteArray(0) }
        if (!GCx.eq(expect, got)) return JSONObject().put("ok", false).put("err", "auth")
        if (!fresh(gid, n, ts)) return JSONObject().put("ok", false).put("err", "replay")
        val key = GCx.hmac(tk, "key|$mid")
        store.putInvite(inv.copy(used = true))
        val old = store.member(gid, mid)
        val m = GMember(gid, mid, name, install, env.now(), "active", env.now(), 0L, remote, req.optInt("port"), GCx.b64(key),
            "", false, 0L)
        store.putMember(m)
        env.event(GEvent.Joined(gid, m))
        val body = JSONObject().put("ok", true).put("adminName", g.adminName).put("adminId", g.adminId).put("joinedTs", env.now())
            .put("rejoin", old != null).put("sn", snapFor(g, mid))
        // reply is sealed with the member key: only someone who knew the token can read it
        return sealed(key, gid, mid, body)
    }

    private fun err(e: String) = JSONObject().put("ok", false).put("err", e)

    private fun message(req: JSONObject, remote: String): JSONObject {
        val gid = req.optString("gid"); val mid = req.optString("mid")
        val g = store.group(gid) ?: return err("nogroup")
        val key: ByteArray; val member: GMember?
        var rival = false
        if (g.role == "admin") {
            if (mid == env.self().id && g.keyB64.isNotEmpty()) { rival = true; member = null; key = GCx.unb64(g.keyB64) }
            else {
                member = store.member(gid, mid) ?: return err("unknown").also { if (GX.epoch(g) > 1) it.put("tk", true) }
                key = GCx.unb64(member.keyB64)
            }
        } else if (g.role == "member") {
            if (mid != env.self().id) return err("unknown")
            member = null; key = GCx.unb64(g.keyB64)
        } else return err("nogroup")
        val body = opened(key, gid, mid, req) ?: return err("auth")
        if (Math.abs(env.now() - body.optLong("ts")) > SKEW_MS) return err("skew")
        if (body.optInt("pv", 1) > PV) return err("newer")
        if (!fresh(gid, body.optString("n"), body.optLong("ts"))) return err("replay")
        val reply = if (rival) rivalHandle(g, body, remote) else if (g.role == "admin") adminHandle(g, member!!, body, remote) else memberHandle(g, body, remote)
        return sealed(key, gid, mid, reply)
    }

    /* ---------------- succession ---------------- */

    private fun succIds(gid: String): List<String> =
        store.members(gid).filter { it.status == "active" }.sortedWith(compareBy({ it.joinedTs }, { it.id })).take(MAX_SUCC).map { it.id }

    /** What a member learns from the admin: the admin epoch, its own successor rank and, for successors, the roster with keys. */
    private fun snapFor(g: GGroup, memberId: String): JSONObject {
        val rank = succIds(g.gid).indexOf(memberId) + 1
        return JSONObject().put("ep", GX.epoch(g)).put("rank", rank)
    }

    private fun applySn(g: GGroup, b: JSONObject): GGroup {
        val sn = b.optJSONObject("sn") ?: return GX.edit(g) { it.put("un", 0L).put("fails", 0).put("ng", 0L).put("ngn", 0) }
        if (sn.optInt("ep", 1) < GX.epoch(g)) return g
        return GX.edit(g) { o ->
            o.put("ep", sn.optInt("ep", 1)).put("rank", sn.optInt("rank", 0))
            o.remove("snap")
            if (sn.optInt("rank", 0) == 0) { o.remove("vault"); o.remove("vts") }
            o.put("un", 0L).put("fails", 0).put("ng", 0L).put("ngn", 0)
        }
    }

    private fun info(g: GGroup) = JSONObject().put("ep", GX.epoch(g)).put("aid", if (g.role == "admin") env.self().id else g.adminId)
        .put("aname", if (g.role == "admin") env.self().name else g.adminName).put("port", if (g.role == "admin") port else g.adminPort)
        .put("host", if (g.role == "admin") "" else g.adminHost)

    private fun superseded(g: GGroup) = info(g).put("ok", false).put("superseded", true)

    /** A message addressed to us by our own member key while we are admin: a rival successor or the old admin. */
    private fun rivalHandle(g: GGroup, b: JSONObject, remote: String): JSONObject =
        if (b.optString("type") == "newadmin") acceptNewAdmin(g, b, remote) else superseded(g)

    private fun beats(ep: Int, aid: String, g: GGroup): Boolean { val cur = GX.epoch(g); return ep > cur || (ep == cur && aid < g.adminId) }

    private fun acceptNewAdmin(g: GGroup, b: JSONObject, remote: String): JSONObject {
        val ep = b.optInt("ep"); val aid = b.optString("aid"); val aname = b.optString("aname").take(40)
        val port = b.optInt("port")
        if (aid.isEmpty() || port !in 1..65535) return err("bad")
        if (g.role == "member" && aid == g.adminId && ep == GX.epoch(g)) {
            store.putGroup(g.copy(adminHost = remote, adminPort = port)); return JSONObject().put("ok", true)
        }
        if (g.role == "admin" && aid == env.self().id) return JSONObject().put("ok", true)
        if (!beats(ep, aid, g)) return superseded(g)
        if (g.role == "admin") {
            val keep = g.keyB64; val joined = g.joinedTs; val created = g.createdTs
            store.deleteGroup(g.gid)
            store.putGroup(GGroup(g.gid, "member", g.ssid, aid, aname, remote, port, keep, created, joined, 0L, "", true, JSONObject().put("ep", ep).toString()))
            env.event(GEvent.Superseded(g.gid, aname))
        } else {
            store.putGroup(GX.edit(g.copy(adminId = aid, adminName = aname, adminHost = remote, adminPort = port, pendingReport = true, lastError = "")) { it.put("ep", ep).put("un", 0L).put("fails", 0).put("ng", 0L).put("ngn", 0).remove("rank"); it.remove("snap"); it.remove("vault"); it.remove("vts") })
            env.event(GEvent.AdminChanged(g.gid, aname, false))
        }
        return JSONObject().put("ok", true)
    }

    /** A member told us (or we learned) that a newer admin exists. */
    private fun handleSuperseded(g: GGroup, b: JSONObject, fallbackHost: String): Boolean {
        val ep = b.optInt("ep"); val aid = b.optString("aid"); val aname = b.optString("aname").take(40)
        if (aid.isEmpty() || aid == env.self().id || !beats(ep, aid, g)) return false
        val host = b.optString("host").ifEmpty { fallbackHost }; val port = b.optInt("port")
        val keep = g.keyB64; val joined = g.joinedTs; val created = g.createdTs
        store.deleteGroup(g.gid)
        if (keep.isNotEmpty() && host.isNotEmpty() && port in 1..65535)
            store.putGroup(GGroup(g.gid, "member", g.ssid, aid, aname, host, port, keep, created, joined, 0L, "", true, JSONObject().put("ep", ep).toString()))
        env.event(GEvent.Superseded(g.gid, aname))
        return true
    }

    /** The hidden copy this phone holds for the group, opened only at takeover time. */
    private fun vaultOf(g: GGroup): JSONObject? {
        val st = GX.o(g).optString("vault")
        if (st.isEmpty()) return null
        return try {
            val pt = env.vaultOpen(GCx.unb64(st)) ?: return null
            JSONObject(String(gunzip(pt), Charsets.UTF_8))
        } catch (e: Throwable) { null }
    }

    private fun gzip(b: ByteArray): ByteArray { val bo = java.io.ByteArrayOutputStream(); java.util.zip.GZIPOutputStream(bo).use { it.write(b) }; return bo.toByteArray() }
    private fun gunzip(b: ByteArray): ByteArray = java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(b)).use { it.readBytes() }

    private fun daysOf(a: JSONArray?): List<GDay> {
        val out = ArrayList<GDay>()
        if (a == null) return out
        for (i in 0 until minOf(a.length(), 4000)) {
            val x = a.optJSONArray(i) ?: continue
            val d = x.optString(0); val v = x.optLong(1)
            if (d.length == 10 && v >= 0) out.add(GDay(d, v))
        }
        return out
    }

    private fun takeOver(g: GGroup, snap: JSONObject, probeNow: Boolean = true) {
        val me = env.self(); val ep = GX.epoch(g) + 1; val now = env.now()
        val oldId = g.adminId; val oldName = g.adminName
        store.deleteGroup(g.gid)
        store.putGroup(GGroup(g.gid, "admin", g.ssid, me.id, me.name, "", 0, g.keyB64, snap.optLong("created", g.createdTs), g.joinedTs, now, "", false,
            JSONObject().put("ep", ep).put("took", now).put("prev", g.adminName).toString()))
        val arr = snap.optJSONArray("members") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val a = arr.optJSONObject(i) ?: continue
            val id = a.getString("id")
            if (id == me.id) continue
            val st = a.optString("status", "active")
            if (st == "revoked") continue
            store.putMember(GMember(g.gid, id, a.optString("name"), a.optLong("install"), a.optLong("joined"), st, 0L, 0L,
                a.optString("host"), a.optInt("port"), a.getString("key"), if (st == "active") "ann" else "", false, a.optLong("left", 0L)))
            val d = daysOf(a.optJSONArray("days")); if (d.isNotEmpty()) store.upsertDays(g.gid, id, d)
        }
        // the old admin stays in the list as a member whose history is kept
        val adm = snap.optJSONObject("adm")
        if (adm != null && adm.optString("id").isNotEmpty() && adm.optString("id") != me.id) {
            store.putMember(GMember(g.gid, adm.getString("id"), adm.optString("name", oldName), adm.optLong("install"), snap.optLong("created", g.createdTs), "left", 0L, now, "", 0, "", "", false, now))
            val d = daysOf(adm.optJSONArray("days")); if (d.isNotEmpty()) store.upsertDays(g.gid, adm.getString("id"), d)
        } else if (oldId.isNotEmpty() && oldId != me.id && store.member(g.gid, oldId) == null) {
            store.putMember(GMember(g.gid, oldId, oldName, 0L, g.createdTs, "left", 0L, now, "", 0, "", "", false, now))
        }
        env.event(GEvent.AdminChanged(g.gid, me.name, true))
        if (probeNow) adminProbe(g.gid)
    }

    private fun maybeTakeOver(g: GGroup): Boolean {
        val o = GX.o(g); val rank = o.optInt("rank", 0)
        if (rank !in 1..MAX_SUCC) return false
        val snap = vaultOf(g) ?: return false
        val now = env.now()
        val un = o.optLong("un", 0); val fails = o.optInt("fails", 0); val ng = o.optLong("ng", 0); val ngn = o.optInt("ngn", 0)
        val slow = un > 0 && fails >= MIN_FAILS && now - un >= TAKEOVER_MS + (rank - 1) * TAKEOVER_STEP_MS
        val fast = ng > 0 && ngn >= 2 && now - ng >= NOGROUP_STEP_MS * rank
        if (!slow && !fast) return false
        takeOver(g, snap)
        return true
    }

    /** Count an admin failure. Only counts while we are on the same subnet as the admin, so a same-named Wi-Fi elsewhere never triggers a takeover. */
    private fun noteDown(g0: GGroup, r: GRes, definitive: Boolean): GRes {
        var g = g0.copy(lastError = r.name.lowercase(), pendingReport = true)
        val me = env.localHost()
        val sameNet = me == null || g.adminHost.isEmpty() || GX.sub(me) == GX.sub(g.adminHost)
        // Only evidence that the phone is online but the app is gone counts. A timeout (phone off, away, other Wi-Fi) never does.
        val evidence = definitive || r == GRes.REFUSED
        if (sameNet && evidence) {
            val now = env.now()
            g = GX.edit(g) { o ->
                if (definitive) { if (o.optLong("ng", 0) == 0L) o.put("ng", now); o.put("ngn", o.optInt("ngn", 0) + 1) }
                else { if (o.optLong("un", 0) == 0L) o.put("un", now); o.put("fails", o.optInt("fails", 0) + 1) }
            }
        }
        store.putGroup(g)
        if (sameNet && evidence && maybeTakeOver(g)) return GRes.TOOK_OVER
        return r
    }

    private fun adminHandle(g: GGroup, m0: GMember, b: JSONObject, remote: String): JSONObject {
        var m = m0
        if (m.status == "revoked") return JSONObject().put("ok", false).put("revoked", true)
        when (b.optString("type")) {
            "report" -> {
                val rep = b.optInt("ep", 0)
                if (rep > GX.epoch(g)) {
                    val adm = b.optJSONObject("adm")
                    if (adm != null) { val bi = JSONObject().put("ep", rep).put("aid", adm.optString("aid")).put("aname", adm.optString("aname")).put("host", adm.optString("host")).put("port", adm.optInt("port")); if (handleSuperseded(g, bi, remote)) return JSONObject().put("ok", false).put("superseded", true) }
                }
                val arr = b.optJSONArray("days") ?: JSONArray()
                val days = ArrayList<GDay>()
                for (i in 0 until minOf(arr.length(), 4000)) {
                    val a = arr.optJSONArray(i) ?: continue
                    val d = a.optString(0); val v = a.optLong(1)
                    if (d.length == 10 && v >= 0) days.add(GDay(d, v))
                }
                store.upsertDays(g.gid, m.id, days)
                m = m.copy(
                    name = b.optString("name").trim().take(40).ifEmpty { m.name }, installTs = b.optLong("install", m.installTs),
                    status = "active", lastContact = env.now(), lastReportTs = env.now(), host = remote, port = b.optInt("port", m.port),
                    probe = "ok", leftTs = 0L,
                )
                store.putMember(m)
                env.event(GEvent.Reported(g.gid, m))
                if (b.optBoolean("notify")) env.event(GEvent.SyncAsked(g.gid, m.name, false))
                return JSONObject().put("ok", true).put("adminTs", env.now()).put("sn", snapFor(g, m.id)).put("aid", g.adminId).put("aname", g.adminName).put("bv", boardVersion(g))
            }
            "board" -> {
                if (m.status != "active") return JSONObject().put("ok", false).put("err", "gone")
                return JSONObject().put("ok", true).put("bv", boardVersion(g)).put("v", GCx.b64(gzip(boardPayload(g).toString().toByteArray(Charsets.UTF_8))))
            }
            "leave" -> {
                m = m.copy(status = "left", leftTs = env.now(), lastContact = env.now())
                store.putMember(m)
                env.event(GEvent.Left(g.gid, m))
                return JSONObject().put("ok", true)
            }
            "ping" -> {
                m = m.copy(lastContact = env.now(), host = remote, port = b.optInt("port", m.port), probe = "ok")
                store.putMember(m)
                return JSONObject().put("ok", true)
            }
        }
        return JSONObject().put("ok", false).put("err", "bad")
    }

    private fun memberHandle(g: GGroup, b: JSONObject, remote: String): JSONObject {
        if (b.optString("type") == "newadmin") return acceptNewAdmin(g, b, remote)
        val aep = b.optInt("ep", 0)
        if (aep != 0 && aep < GX.epoch(g)) return superseded(g)
        when (b.optString("type")) {
            "sync" -> {
                env.event(GEvent.SyncAsked(g.gid, g.adminName, true))
                return JSONObject().put("ok", true)
            }
            "revoke" -> {
                store.deleteGroup(g.gid)
                env.event(GEvent.Revoked(g.gid, g.adminName))
                return JSONObject().put("ok", true)
            }
            "ping" -> return JSONObject().put("ok", true)
            "vault" -> {
                // hidden, encrypted copy of the whole group for a backup admin; never shown, never exposed by any call
                val raw = try { GCx.unb64(b.optString("v")) } catch (e: Throwable) { return err("bad") }
                try { gunzip(raw) } catch (e: Throwable) { return err("bad") }
                synchronized(lockFor(g.gid)) {
                    val cur = store.group(g.gid) ?: return err("nogroup")
                    if (cur.role != "member" || aep != 0 && aep < GX.epoch(cur)) return err("stale")
                    val sealedBytes = env.vaultSeal(raw)
                    store.putGroup(GX.edit(cur) { it.put("vault", GCx.b64(sealedBytes)).put("vts", env.now()) })
                }
                return JSONObject().put("ok", true)
            }
            "handover" -> {
                // the admin is leaving on purpose and picked us
                synchronized(lockFor(g.gid)) {
                    val cur = store.group(g.gid) ?: return err("nogroup")
                    if (cur.role != "member") return err("stale")
                    val vs = vaultOf(cur) ?: return err("novault")
                    takeOver(cur, vs, false)
                }
                Thread { try { adminProbe(g.gid) } catch (e: Throwable) {} }.also { it.isDaemon = true }.start()
                return JSONObject().put("ok", true)
            }
        }
        return JSONObject().put("ok", false).put("err", "bad")
    }

    /* ---------------- admin actions ---------------- */

    fun createGroup(ssid: String): GGroup {
        localGroupFor(ssid)?.let { if (it.role == "admin") return it }
        val me = env.self()
        val g = GGroup(GCx.newId(), "admin", ssid, me.id, me.name, "", 0, "", env.now(), env.now())
        store.putGroup(g)
        return g
    }

    fun newInvite(gid: String): GInvite? {
        val g = store.group(gid) ?: return null
        if (g.role != "admin") return null
        val host = env.localHost() ?: return null
        val tok = GCx.b64(GCx.rand(24))
        val exp = env.now() + INVITE_TTL_MS
        store.putInvite(GPendingInvite(gid, GInvite.tid(tok), tok, exp, false))
        return GInvite(gid, tok, host, port, g.ssid, env.self().name, env.self().id, exp)
    }

    /** Admin asks one member (or all active members) to sync now. */
    fun adminSyncNow(gid: String, memberId: String?): Map<String, GRes> {
        val g = store.group(gid) ?: return emptyMap()
        val out = LinkedHashMap<String, GRes>()
        for (m in store.members(gid)) {
            if (memberId != null && m.id != memberId) continue
            if (m.status != "active") continue
            val r = pushToMember(g, m, if (m.probe == "ann") "newadmin" else "sync")
            out[m.id] = r
            if (r == GRes.SUPERSEDED) return out
            val cur = store.member(gid, m.id) ?: continue
            store.putMember(cur.copy(pendingSync = r != GRes.OK && cur.probe != "ann", probe = if (cur.probe == "ann" && r != GRes.OK) "ann" else probeOf(r, cur.probe), lastContact = if (r == GRes.OK) env.now() else cur.lastContact))
        }
        return out
    }

    private fun probeOf(r: GRes, old: String) = when (r) { GRes.OK -> "ok"; GRes.REFUSED -> "refused"; GRes.TIMEOUT, GRes.NOT_ON_NETWORK -> "timeout"; else -> old }

    private fun pushToMember(g: GGroup, m: GMember, type: String): GRes {
        if (env.ssid() != g.ssid) return GRes.NOT_ON_NETWORK
        if (m.host.isEmpty() || m.port == 0) return GRes.NO_ADDRESS
        return try {
            val key = GCx.unb64(m.keyB64)
            val body = JSONObject().put("type", type).put("ep", GX.epoch(g))
            if (type == "newadmin") body.put("aid", env.self().id).put("aname", env.self().name).put("port", port)
            val resp = call(m.host, m.port, sealed(key, g.gid, m.id, body))
            val b = opened(key, g.gid, m.id, resp)
            if (b != null && b.optBoolean("superseded")) { if (handleSuperseded(g, b, m.host)) GRes.SUPERSEDED else GRes.PROTOCOL }
            else if (b != null && b.optBoolean("ok")) GRes.OK else if (resp.optString("err") == "auth" || b == null) GRes.AUTH else GRes.PROTOCOL
        } catch (e: Throwable) { classify(e) }
    }

    /** Probe members we have not heard from; sets "refused" (phone answers, app is not running) or "timeout". */
    fun adminProbe(gid: String): Int {
        val g = store.group(gid) ?: return 0
        var n = 0
        for (m in store.members(gid)) {
            if (m.status != "active") continue
            if (env.now() - m.lastContact < STALE_MS && !m.pendingSync && m.probe != "ann") continue
            val r = pushToMember(g, m, if (m.probe == "ann") "newadmin" else if (m.pendingSync) "sync" else "ping")
            if (r == GRes.SUPERSEDED) return n
            val cur = store.member(gid, m.id) ?: continue
            store.putMember(cur.copy(probe = if (cur.probe == "ann" && r != GRes.OK) "ann" else probeOf(r, cur.probe), lastContact = if (r == GRes.OK) env.now() else cur.lastContact, pendingSync = if (r == GRes.OK) false else cur.pendingSync))
            n++
        }
        try { pushVaults(gid) } catch (e: Throwable) { }
        return n
    }

    private val lastVault = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()

    private fun vaultPayload(g: GGroup): JSONObject {
        val me = env.self()
        val arr = JSONArray()
        for (m in store.members(g.gid)) {
            if (m.status == "revoked") continue
            val days = JSONArray(); for (d in store.days(g.gid, m.id)) days.put(JSONArray().put(d.date).put(d.bytes))
            arr.put(JSONObject().put("id", m.id).put("name", m.name).put("install", m.installTs).put("joined", m.joinedTs).put("status", m.status)
                .put("left", m.leftTs).put("key", m.keyB64).put("host", m.host).put("port", m.port).put("days", days))
        }
        val own = JSONArray(); for (d in env.days(g.ssid, 0L)) own.put(JSONArray().put(d.date).put(d.bytes))
        return JSONObject().put("created", g.createdTs).put("ep", GX.epoch(g))
            .put("adm", JSONObject().put("id", me.id).put("name", me.name).put("install", me.installTs).put("days", own))
            .put("members", arr)
    }

    /** What every member may see: names and per-day totals of everyone on the network, including the admin. No keys, no addresses, no app data. */
    private fun boardPayload(g: GGroup): JSONObject {
        val me = env.self()
        val arr = JSONArray()
        for (m in store.members(g.gid)) {
            if (m.status == "revoked") continue
            val days = JSONArray(); for (d in store.days(g.gid, m.id)) days.put(JSONArray().put(d.date).put(d.bytes))
            arr.put(JSONObject().put("id", m.id).put("name", m.name).put("install", m.installTs).put("joined", m.joinedTs).put("status", m.status)
                .put("left", m.leftTs).put("lr", m.lastReportTs).put("days", days))
        }
        val own = JSONArray(); for (d in env.days(g.ssid, 0L)) own.put(JSONArray().put(d.date).put(d.bytes))
        return JSONObject().put("adm", JSONObject().put("id", me.id).put("name", me.name).put("install", me.installTs).put("days", own).put("lr", env.now()))
            .put("members", arr)
    }

    private fun boardVersion(g: GGroup): String {
        val sb = StringBuilder()
        for (m in store.members(g.gid)) sb.append(m.id).append(m.status).append(m.lastReportTs).append(m.name).append(';')
        sb.append(env.days(g.ssid, 0L).sumOf { it.bytes }).append(env.self().name)
        return GCx.b64(MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray(Charsets.UTF_8))).take(16)
    }

    /** Member side: fetch the board from the admin and keep it for the Group screen. */
    private fun fetchBoard(g: GGroup, host: String, key: ByteArray): Boolean {
        val me = env.self()
        return try {
            val resp = call(host, g.adminPort, sealed(key, g.gid, me.id, JSONObject().put("type", "board").put("ep", GX.epoch(g))))
            val b = opened(key, g.gid, me.id, resp) ?: return false
            if (!b.optBoolean("ok")) return false
            val bo = JSONObject(String(gunzip(GCx.unb64(b.optString("v"))), Charsets.UTF_8))
            store.clearRoster(g.gid)
            fun put(a: JSONObject, st: String) {
                val id = a.optString("id"); if (id.isEmpty() || id == me.id) return
                store.putMember(GMember(g.gid, id, a.optString("name").take(40), a.optLong("install"), a.optLong("joined"), st, a.optLong("lr"), a.optLong("lr"), "", 0, ""))
                val d = daysOf(a.optJSONArray("days")); if (d.isNotEmpty()) store.upsertDays(g.gid, id, d)
            }
            bo.optJSONObject("adm")?.let { put(it, "active") }
            val arr = bo.optJSONArray("members") ?: JSONArray()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { put(it, it.optString("status", "active")) }
            true
        } catch (e: Throwable) { false }
    }

    /** Admin copies the whole group (every member's days, the admin's own days, roster) to the backup admins. They store it encrypted and hidden. Returns how many accepted. */
    fun pushVaults(gid: String, force: Boolean = false): Int {
        val g = store.group(gid) ?: return 0
        if (g.role != "admin" || env.ssid() != g.ssid) return 0
        val succ = succIds(gid)
        if (succ.isEmpty()) return 0
        val payload = vaultPayload(g).toString().toByteArray(Charsets.UTF_8)
        val h = GCx.b64(MessageDigest.getInstance("SHA-256").digest(payload))
        val gz = GCx.b64(gzip(payload))
        var n = 0
        for (id in succ) {
            val m = store.member(gid, id) ?: continue
            if (m.host.isEmpty() || m.port == 0) continue
            val k = "$gid|$id"; val last = lastVault[k]
            if (!force && last != null && (last.second == h || env.now() - last.first < VAULT_MIN_MS)) continue
            lastVault[k] = env.now() to "pending"
            try {
                val key = GCx.unb64(m.keyB64)
                val body = JSONObject().put("type", "vault").put("ep", GX.epoch(g)).put("v", gz)
                val resp = call(m.host, m.port, sealed(key, gid, m.id, body))
                val b = opened(key, gid, m.id, resp)
                if (b != null && b.optBoolean("ok")) { lastVault[k] = env.now() to h; n++ }
            } catch (e: Throwable) { }
        }
        return n
    }

    /** The admin leaves on purpose: the first reachable backup admin takes over with all the data. */
    fun adminLeave(gid: String): GRes {
        val g = store.group(gid) ?: return GRes.NO_GROUP
        if (g.role != "admin") return GRes.NO_GROUP
        if (store.members(gid).none { it.status == "active" }) { store.deleteGroup(gid); return GRes.OK }
        if (env.ssid() != g.ssid) return GRes.NOT_ON_NETWORK
        pushVaults(gid, true)
        var last = GRes.NO_ADDRESS
        for (id in succIds(gid)) {
            val m = store.member(gid, id) ?: continue
            val r = pushToMember(g, m, "handover")
            if (r == GRes.OK) { store.deleteGroup(gid); lastVault.keys.removeAll { it.startsWith("$gid|") }; return GRes.OK }
            last = r
        }
        return last
    }

    fun adminRemove(gid: String, memberId: String): GRes {
        val g = store.group(gid) ?: return GRes.NO_GROUP
        val m = store.member(gid, memberId) ?: return GRes.NO_GROUP
        store.putMember(m.copy(status = "revoked", leftTs = env.now(), pendingSync = false))
        return pushToMember(g, m, "revoke")
    }

    fun adminCloseGroup(gid: String) {
        val g = store.group(gid) ?: return
        for (m in store.members(gid)) if (m.status == "active") pushToMember(g, m, "revoke")
        store.deleteGroup(gid)
    }

    /* ---------------- member actions ---------------- */

    /** Last join attempt: this phone's address and the admin's, for the error message. */
    @Volatile var lastDiag: Pair<String?, String> = Pair(null, "")
    @Volatile var lastErr: String = ""
    private fun noteErr(e: Throwable) { lastErr = e.javaClass.simpleName + (e.message?.let { ": " + it.take(60) } ?: "") }

    private fun callRetry(host: String, p: Int, req: JSONObject, tries: Int = 3): JSONObject {
        var last: Throwable? = null
        repeat(tries) { i ->
            try { return call(host, p, req) } catch (e: Throwable) { last = e; if (i < tries - 1) Thread.sleep(500) }
        }
        throw last ?: java.io.IOException("call")
    }

    fun join(inv: GInvite): GRes {
        val me = env.self()
        lastDiag = Pair(env.localHost(), inv.host); lastErr = ""
        if (env.now() > inv.exp) return GRes.EXPIRED
        if (env.ssid() != inv.ssid) return GRes.NOT_ON_NETWORK
        if (store.group(inv.gid)?.role == "admin") return GRes.BAD_INVITE
        if (store.groups().any { it.ssid == inv.ssid && it.gid != inv.gid && (it.role == "admin" || it.role == "member") }) return GRes.GROUP_EXISTS
        if (inv.adminId == me.id) return GRes.BAD_INVITE
        val tk = try { GCx.unb64(inv.token) } catch (e: Throwable) { return GRes.BAD_INVITE }
        val ts = env.now(); val n = GCx.b64(GCx.rand(12))
        val proof = GCx.b64(GCx.hmac(tk, "join|${inv.gid}|${me.id}|${me.name}|${me.installTs}|$ts|$n"))
        val req = JSONObject().put("t", "join").put("gid", inv.gid).put("mid", me.id).put("name", me.name)
            .put("install", me.installTs).put("ts", ts).put("n", n).put("tid", GInvite.tid(inv.token)).put("proof", proof).put("port", port)
        var host = inv.host
        val resp: JSONObject = try { callRetry(host, inv.port, req) } catch (e: Throwable) {
            noteErr(e)
            val g0 = GGroup(inv.gid, "member", inv.ssid, inv.adminId, inv.adminName, inv.host, inv.port, "", env.now(), env.now())
            val h2 = env.findHost(g0) ?: return classify(e)
            host = h2
            try { callRetry(h2, inv.port, req, 2) } catch (e2: Throwable) { noteErr(e2); return classify(e2) }
        }
        val key = GCx.hmac(tk, "key|${me.id}")
        if (!resp.optBoolean("ok", true) && resp.has("err")) {
            return when (resp.optString("err")) { "expired" -> GRes.EXPIRED; "used", "badinvite", "nogroup" -> GRes.BAD_INVITE; "auth" -> GRes.AUTH; "offnet" -> GRes.NOT_ON_NETWORK; else -> GRes.PROTOCOL }
        }
        val b = opened(key, inv.gid, me.id, resp) ?: return GRes.AUTH
        if (!b.optBoolean("ok") || b.optString("adminId") != inv.adminId) return GRes.AUTH
        val g1 = GGroup(inv.gid, "member", inv.ssid, inv.adminId, b.optString("adminName", inv.adminName), host, inv.port,
            GCx.b64(key), env.now(), env.now(), 0L, "", true)
        store.putGroup(applySn(g1, b))
        return GRes.OK
    }

    /** Send our usage on the group network to the admin. notify=true when the user pressed "Sync now". */
    fun memberReport(gid: String, notify: Boolean): GRes = synchronized(lockFor(gid)) { memberReport0(gid, notify) }

    private fun memberReport0(gid: String, notify: Boolean): GRes {
        var g = store.group(gid) ?: return GRes.NO_GROUP
        if (g.role != "member") return GRes.NO_GROUP
        if (env.ssid() != g.ssid) { store.putGroup(g.copy(lastError = "offnet", pendingReport = true)); return GRes.NOT_ON_NETWORK }
        val me = env.self()
        val key = GCx.unb64(g.keyB64)
        val days = JSONArray()
        for (d in env.days(g.ssid, 0L)) days.put(JSONArray().put(d.date).put(d.bytes))
        val body = JSONObject().put("type", "report").put("name", me.name).put("install", me.installTs).put("port", port)
            .put("notify", notify).put("days", days).put("ep", GX.epoch(g))
            .put("adm", JSONObject().put("aid", g.adminId).put("aname", g.adminName).put("host", g.adminHost).put("port", g.adminPort))
        val req = sealed(key, gid, me.id, body)
        var resp: JSONObject
        try { resp = call(g.adminHost, g.adminPort, req) } catch (e: Throwable) {
            val h2 = env.findHost(g) ?: return noteDown(g, classify(e), false)
            try { resp = call(h2, g.adminPort, req); g = g.copy(adminHost = h2) } catch (e2: Throwable) { return noteDown(g, classify(e2), false) }
        }
        val b = opened(key, gid, me.id, resp)
        if (b == null) {
            when (resp.optString("err")) {
                "replay", "skew" -> { store.putGroup(g.copy(lastError = "clock", pendingReport = true)); return GRes.PROTOCOL }
                "newer" -> { store.putGroup(g.copy(lastError = "version", pendingReport = true)); return GRes.PROTOCOL }
                "nogroup" -> return noteDown(g, GRes.REFUSED, true)
                "unknown" -> {
                    if (resp.optBoolean("tk")) { store.putGroup(g.copy(lastError = "rejoin", pendingReport = false)); return GRes.AUTH }
                    store.deleteGroup(gid); env.event(GEvent.Revoked(gid, g.adminName)); return GRes.REVOKED
                }
            }
            store.putGroup(g.copy(lastError = "auth", pendingReport = true)); return GRes.AUTH
        }
        if (b.optBoolean("revoked")) { store.deleteGroup(gid); env.event(GEvent.Revoked(gid, g.adminName)); return GRes.REVOKED }
        if (b.optBoolean("superseded")) { store.putGroup(g.copy(lastError = "protocol", pendingReport = true)); return GRes.PROTOCOL }
        if (!b.optBoolean("ok")) { store.putGroup(g.copy(lastError = "protocol", pendingReport = true)); return GRes.PROTOCOL }
        g = applySn(g, b)
        val bv = b.optString("bv")
        if (bv.isNotEmpty() && bv != GX.o(g).optString("bv") && fetchBoard(g, g.adminHost, key)) g = GX.edit(g) { it.put("bv", bv) }
        val aid = b.optString("aid")
        if (aid.isNotEmpty() && aid != g.adminId) {
            g = g.copy(adminId = aid, adminName = b.optString("aname", g.adminName).ifEmpty { g.adminName })
            env.event(GEvent.AdminChanged(gid, g.adminName, false))
        }
        store.putGroup(g.copy(lastSyncTs = env.now(), lastError = "", pendingReport = false))
        return GRes.OK
    }

    /** Leave the group. Local data goes at once; the admin is told as soon as it can be reached. */
    fun memberLeave(gid: String): GRes {
        val g = store.group(gid) ?: return GRes.NO_GROUP
        if (g.role != "member") return GRes.NO_GROUP
        store.putGroup(g.copy(role = "left", pendingReport = true))
        return retryLeave(gid)
    }

    fun retryLeave(gid: String): GRes {
        val g = store.group(gid) ?: return GRes.NO_GROUP
        if (g.role != "left") return GRes.NO_GROUP
        if (env.ssid() != g.ssid) return GRes.NOT_ON_NETWORK
        val me = env.self()
        return try {
            val key = GCx.unb64(g.keyB64)
            val resp = call(g.adminHost, g.adminPort, sealed(key, gid, me.id, JSONObject().put("type", "leave")))
            val b = opened(key, gid, me.id, resp)
            if (b != null || resp.optString("err") == "unknown" || resp.optBoolean("revoked")) { store.deleteGroup(gid); GRes.OK } else GRes.AUTH
        } catch (e: Throwable) { classify(e) }
    }
}

/** Tiny blocking TCP server around GEngine.handle. */
class GServer(private val engine: GEngine) {
    @Volatile private var ss: ServerSocket? = null
    @Volatile private var running = false
    @Volatile private var acceptor: Thread? = null

    fun start(preferred: Int): Int {
        stop()
        val s = try { ServerSocket().also { it.reuseAddress = true; it.bind(InetSocketAddress(preferred)) } } catch (e: Throwable) { ServerSocket(0) }
        ss = s; running = true
        engine.port = s.localPort
        val th = Thread({
            while (running) {
                val c = try { s.accept() } catch (e: Throwable) { break }
                Thread({ serve(c) }, "nm-group-conn").also { it.isDaemon = true }.start()
            }
        }, "nm-group-accept")
        th.isDaemon = true; th.start(); acceptor = th
        return s.localPort
    }

    private fun serve(c: Socket) {
        try {
            c.use {
                it.soTimeout = GEngine.IO_MS
                val i = DataInputStream(it.getInputStream()); val o = DataOutputStream(it.getOutputStream())
                val n = i.readInt()
                if (n < 0 || n > GEngine.MAX_FRAME) return
                val b = ByteArray(n); i.readFully(b)
                val out = engine.handle(b, (it.remoteSocketAddress as? InetSocketAddress)?.address?.hostAddress ?: "")
                o.writeInt(out.size); o.write(out); o.flush()
            }
        } catch (e: Throwable) { /* peer went away */ }
    }

    fun stop() {
        running = false
        try { ss?.close() } catch (e: Throwable) {}
        ss = null
        try { acceptor?.join(1500) } catch (e: Throwable) {}
        acceptor = null
    }
}

/** Totals the admin shows for one member (never per app). */
data class GStats(val today: Long, val last7: Long, val month: Long, val total: Long, val firstDay: String?, val lastDay: String?) {
    companion object {
        fun compute(days: List<GDay>, today: LocalDate): GStats {
            val t = today.toString()
            val from7 = today.minusDays(6).toString()
            val monthPrefix = today.toString().substring(0, 7)
            var d = 0L; var w = 0L; var m = 0L; var all = 0L
            for (x in days) {
                all += x.bytes
                if (x.date == t) d += x.bytes
                if (x.date >= from7 && x.date <= t) w += x.bytes
                if (x.date.startsWith(monthPrefix) && x.date <= t) m += x.bytes
            }
            return GStats(d, w, m, all, days.minByOrNull { it.date }?.date, days.maxByOrNull { it.date }?.date)
        }
        /** Inclusive range, both ends yyyy-MM-dd. Reversed ends are swapped. */
        fun range(days: List<GDay>, a: LocalDate, b: LocalDate): Long {
            val f = if (a.isAfter(b)) b else a; val t = if (a.isAfter(b)) a else b
            val fs = f.toString(); val ts = t.toString()
            return days.filter { it.date >= fs && it.date <= ts }.sumOf { it.bytes }
        }
    }
}

/** Finds a peer again after its address changed: asks every address of the /24 whether it hosts our group. */
object GScan {
    fun find(prefix: String, port: Int, gid: String, timeoutMs: Int = 400, skip: String? = null, role: String? = "admin"): String? {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(48)
        val found = java.util.concurrent.atomic.AtomicReference<String?>(null)
        try {
            val tasks = (1..254).map { i ->
                val host = "$prefix$i"
                java.util.concurrent.Callable {
                    if (found.get() == null && host != skip) {
                        try {
                            GNet.socket().use { s ->
                                s.connect(InetSocketAddress(host, port), timeoutMs)
                                s.soTimeout = timeoutMs * 2
                                val o = DataOutputStream(s.getOutputStream()); val i2 = DataInputStream(s.getInputStream())
                                val b = JSONObject().put("t", "hello").put("gid", gid).toString().toByteArray()
                                o.writeInt(b.size); o.write(b); o.flush()
                                val n = i2.readInt()
                                if (n in 1..4096) {
                                    val r = ByteArray(n); i2.readFully(r)
                                    val jr = JSONObject(String(r)); if (jr.optBoolean("ok") && (role == null || jr.optString("role") == role)) found.compareAndSet(null, host)
                                }
                            }
                        } catch (e: Throwable) {}
                    }
                    null
                }
            }
            pool.invokeAll(tasks, 20, java.util.concurrent.TimeUnit.SECONDS)
        } finally { pool.shutdownNow() }
        return found.get()
    }
}

/** Finds out whether someone on this /24 already hosts a group for a Wi-Fi name. */
fun GScan.findGroup(prefix: String, port: Int, ssid: String, timeoutMs: Int = 400, skip: String? = null): JSONObject? {
    val pool = java.util.concurrent.Executors.newFixedThreadPool(48)
    val found = java.util.concurrent.atomic.AtomicReference<JSONObject?>(null)
    try {
        val tasks = (1..254).map { i ->
            val host = "$prefix$i"
            java.util.concurrent.Callable {
                if (found.get() == null && host != skip) {
                    try {
                        GNet.socket().use { s ->
                            s.connect(InetSocketAddress(host, port), timeoutMs)
                            s.soTimeout = timeoutMs * 2
                            val o = DataOutputStream(s.getOutputStream()); val i2 = DataInputStream(s.getInputStream())
                            val b = JSONObject().put("t", "who").put("ssid", ssid).toString().toByteArray()
                            o.writeInt(b.size); o.write(b); o.flush()
                            val n = i2.readInt()
                            if (n in 1..4096) {
                                val r = ByteArray(n); i2.readFully(r)
                                val jr = JSONObject(String(r)); if (jr.optBoolean("ok") && jr.optString("gid").isNotEmpty()) found.compareAndSet(null, jr)
                            }
                        }
                    } catch (e: Throwable) {}
                }
                null
            }
        }
        pool.invokeAll(tasks, 20, java.util.concurrent.TimeUnit.SECONDS)
    } finally { pool.shutdownNow() }
    return found.get()
}

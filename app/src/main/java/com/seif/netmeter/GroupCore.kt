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
)

/** status: active, left, revoked. probe: "", ok, refused, timeout. */
data class GMember(
    val gid: String, val id: String, val name: String, val installTs: Long, val joinedTs: Long,
    val status: String, val lastContact: Long, val lastReportTs: Long, val host: String, val port: Int,
    val keyB64: String, val probe: String = "", val pendingSync: Boolean = false, val leftTs: Long = 0,
)

data class GDay(val date: String, val bytes: Long)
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
}

sealed class GEvent {
    data class Joined(val gid: String, val member: GMember) : GEvent()
    data class Left(val gid: String, val member: GMember) : GEvent()
    data class SyncAsked(val gid: String, val fromName: String, val fromAdmin: Boolean) : GEvent()
    data class Revoked(val gid: String, val adminName: String) : GEvent()
    data class Reported(val gid: String, val member: GMember) : GEvent()
}

enum class GRes { OK, NOT_ON_NETWORK, TIMEOUT, REFUSED, AUTH, EXPIRED, BAD_INVITE, NO_GROUP, REVOKED, PROTOCOL, NO_ADDRESS }

class GEngine(val store: GStore, val env: GEnv, var port: Int = 0) {
    companion object {
        const val SKEW_MS = 10 * 60_000L
        const val INVITE_TTL_MS = 10 * 60_000L
        const val MAX_FRAME = 512 * 1024
        const val CONNECT_MS = 2500
        const val IO_MS = 6000
        const val STALE_MS = 45 * 60_000L
        fun classify(e: Throwable): GRes = when (e) {
            is java.net.ConnectException -> if ((e.message ?: "").contains("refused", true)) GRes.REFUSED else GRes.TIMEOUT
            is SocketTimeoutException -> GRes.TIMEOUT
            else -> GRes.TIMEOUT
        }
    }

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
        Socket().use { s ->
            s.connect(InetSocketAddress(host, p), CONNECT_MS)
            s.soTimeout = IO_MS
            val o = DataOutputStream(s.getOutputStream()); val i = DataInputStream(s.getInputStream())
            frameOut(o, req.toString().toByteArray(Charsets.UTF_8))
            return JSONObject(String(frameIn(i), Charsets.UTF_8))
        }
    }

    private fun sealed(key: ByteArray, gid: String, mid: String, body: JSONObject): JSONObject {
        body.put("ts", env.now()).put("n", GCx.b64(GCx.rand(12)))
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
                "join" -> join(req, remoteHost)
                "m" -> message(req, remoteHost)
                else -> JSONObject().put("ok", false).put("err", "bad")
            }
        } catch (e: Throwable) { JSONObject().put("ok", false).put("err", "bad") }
        return r.toString().toByteArray(Charsets.UTF_8)
    }

    private fun hello(req: JSONObject): JSONObject {
        val g = store.group(req.optString("gid"))
        return if (g != null && (g.role == "admin" || g.role == "member")) JSONObject().put("ok", true).put("role", g.role) else JSONObject().put("ok", false).put("err", "nogroup")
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
            .put("rejoin", old != null)
        // reply is sealed with the member key: only someone who knew the token can read it
        return sealed(key, gid, mid, body)
    }

    private fun message(req: JSONObject, remote: String): JSONObject {
        val gid = req.optString("gid"); val mid = req.optString("mid")
        val g = store.group(gid) ?: return JSONObject().put("ok", false).put("err", "nogroup")
        val key: ByteArray; val member: GMember?
        if (g.role == "admin") {
            member = store.member(gid, mid) ?: return JSONObject().put("ok", false).put("err", "unknown")
            key = GCx.unb64(member.keyB64)
        } else if (g.role == "member") {
            if (mid != env.self().id) return JSONObject().put("ok", false).put("err", "unknown")
            member = null; key = GCx.unb64(g.keyB64)
        } else return JSONObject().put("ok", false).put("err", "nogroup")
        val body = opened(key, gid, mid, req) ?: return JSONObject().put("ok", false).put("err", "auth")
        if (!fresh(gid, body.optString("n"), body.optLong("ts"))) return JSONObject().put("ok", false).put("err", "replay")
        val reply = if (g.role == "admin") adminHandle(g, member!!, body, remote) else memberHandle(g, body)
        return sealed(key, gid, mid, reply)
    }

    private fun adminHandle(g: GGroup, m0: GMember, b: JSONObject, remote: String): JSONObject {
        var m = m0
        if (m.status == "revoked") return JSONObject().put("ok", false).put("revoked", true)
        when (b.optString("type")) {
            "report" -> {
                val arr = b.optJSONArray("days") ?: JSONArray()
                val days = ArrayList<GDay>()
                for (i in 0 until minOf(arr.length(), 800)) {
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
                return JSONObject().put("ok", true).put("adminTs", env.now())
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

    private fun memberHandle(g: GGroup, b: JSONObject): JSONObject {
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
        }
        return JSONObject().put("ok", false).put("err", "bad")
    }

    /* ---------------- admin actions ---------------- */

    fun createGroup(ssid: String): GGroup {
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
            val r = pushToMember(g, m, "sync")
            out[m.id] = r
            val cur = store.member(gid, m.id) ?: continue
            store.putMember(cur.copy(pendingSync = r != GRes.OK, probe = probeOf(r, cur.probe), lastContact = if (r == GRes.OK) env.now() else cur.lastContact))
        }
        return out
    }

    private fun probeOf(r: GRes, old: String) = when (r) { GRes.OK -> "ok"; GRes.REFUSED -> "refused"; GRes.TIMEOUT, GRes.NOT_ON_NETWORK -> "timeout"; else -> old }

    private fun pushToMember(g: GGroup, m: GMember, type: String): GRes {
        if (env.ssid() != g.ssid) return GRes.NOT_ON_NETWORK
        if (m.host.isEmpty() || m.port == 0) return GRes.NO_ADDRESS
        return try {
            val key = GCx.unb64(m.keyB64)
            val resp = call(m.host, m.port, sealed(key, g.gid, m.id, JSONObject().put("type", type)))
            val b = opened(key, g.gid, m.id, resp)
            if (b != null && b.optBoolean("ok")) GRes.OK else if (resp.optString("err") == "auth" || b == null) GRes.AUTH else GRes.PROTOCOL
        } catch (e: Throwable) { classify(e) }
    }

    /** Probe members we have not heard from; sets "refused" (phone answers, app is not running) or "timeout". */
    fun adminProbe(gid: String): Int {
        val g = store.group(gid) ?: return 0
        var n = 0
        for (m in store.members(gid)) {
            if (m.status != "active") continue
            if (env.now() - m.lastContact < STALE_MS && !m.pendingSync) continue
            val r = pushToMember(g, m, if (m.pendingSync) "sync" else "ping")
            val cur = store.member(gid, m.id) ?: continue
            store.putMember(cur.copy(probe = probeOf(r, cur.probe), lastContact = if (r == GRes.OK) env.now() else cur.lastContact, pendingSync = if (r == GRes.OK) false else cur.pendingSync))
            n++
        }
        return n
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

    fun join(inv: GInvite): GRes {
        val me = env.self()
        if (env.now() > inv.exp) return GRes.EXPIRED
        if (env.ssid() != inv.ssid) return GRes.NOT_ON_NETWORK
        if (store.group(inv.gid)?.role == "admin") return GRes.BAD_INVITE
        if (inv.adminId == me.id) return GRes.BAD_INVITE
        val tk = try { GCx.unb64(inv.token) } catch (e: Throwable) { return GRes.BAD_INVITE }
        val ts = env.now(); val n = GCx.b64(GCx.rand(12))
        val proof = GCx.b64(GCx.hmac(tk, "join|${inv.gid}|${me.id}|${me.name}|${me.installTs}|$ts|$n"))
        val req = JSONObject().put("t", "join").put("gid", inv.gid).put("mid", me.id).put("name", me.name)
            .put("install", me.installTs).put("ts", ts).put("n", n).put("tid", GInvite.tid(inv.token)).put("proof", proof).put("port", port)
        var host = inv.host
        val resp: JSONObject = try { call(host, inv.port, req) } catch (e: Throwable) {
            val g0 = GGroup(inv.gid, "member", inv.ssid, inv.adminId, inv.adminName, inv.host, inv.port, "", env.now(), env.now())
            val h2 = env.findHost(g0) ?: return classify(e)
            host = h2
            try { call(h2, inv.port, req) } catch (e2: Throwable) { return classify(e2) }
        }
        val key = GCx.hmac(tk, "key|${me.id}")
        if (!resp.optBoolean("ok", true) && resp.has("err")) {
            return when (resp.optString("err")) { "expired" -> GRes.EXPIRED; "used", "badinvite", "nogroup" -> GRes.BAD_INVITE; "auth" -> GRes.AUTH; "offnet" -> GRes.NOT_ON_NETWORK; else -> GRes.PROTOCOL }
        }
        val b = opened(key, inv.gid, me.id, resp) ?: return GRes.AUTH
        if (!b.optBoolean("ok") || b.optString("adminId") != inv.adminId) return GRes.AUTH
        store.putGroup(GGroup(inv.gid, "member", inv.ssid, inv.adminId, b.optString("adminName", inv.adminName), host, inv.port,
            GCx.b64(key), env.now(), env.now(), 0L, "", true))
        return GRes.OK
    }

    /** Send our usage on the group network to the admin. notify=true when the user pressed "Sync now". */
    fun memberReport(gid: String, notify: Boolean): GRes {
        var g = store.group(gid) ?: return GRes.NO_GROUP
        if (g.role != "member") return GRes.NO_GROUP
        if (env.ssid() != g.ssid) { store.putGroup(g.copy(lastError = "offnet", pendingReport = true)); return GRes.NOT_ON_NETWORK }
        val me = env.self()
        val key = GCx.unb64(g.keyB64)
        val days = JSONArray()
        for (d in env.days(g.ssid, g.joinedTs)) days.put(JSONArray().put(d.date).put(d.bytes))
        val body = JSONObject().put("type", "report").put("name", me.name).put("install", me.installTs).put("port", port)
            .put("notify", notify).put("days", days)
        val req = sealed(key, gid, me.id, body)
        var resp: JSONObject
        try { resp = call(g.adminHost, g.adminPort, req) } catch (e: Throwable) {
            val h2 = env.findHost(g)
            if (h2 == null) { val r = classify(e); store.putGroup(g.copy(lastError = r.name.lowercase(), pendingReport = true)); return r }
            try { resp = call(h2, g.adminPort, req); g = g.copy(adminHost = h2) } catch (e2: Throwable) {
                val r = classify(e2); store.putGroup(g.copy(lastError = r.name.lowercase(), pendingReport = true)); return r
            }
        }
        val b = opened(key, gid, me.id, resp)
        if (b == null) {
            if (resp.optString("err") == "replay") { store.putGroup(g.copy(lastError = "clock", pendingReport = true)); return GRes.PROTOCOL }
            if (resp.optBoolean("revoked") || resp.optString("err") == "unknown") {
                store.deleteGroup(gid); env.event(GEvent.Revoked(gid, g.adminName)); return GRes.REVOKED
            }
            store.putGroup(g.copy(lastError = "auth", pendingReport = true)); return GRes.AUTH
        }
        if (b.optBoolean("revoked")) { store.deleteGroup(gid); env.event(GEvent.Revoked(gid, g.adminName)); return GRes.REVOKED }
        if (!b.optBoolean("ok")) { store.putGroup(g.copy(lastError = "protocol", pendingReport = true)); return GRes.PROTOCOL }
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
    fun find(prefix: String, port: Int, gid: String, timeoutMs: Int = 400, skip: String? = null): String? {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(48)
        val found = java.util.concurrent.atomic.AtomicReference<String?>(null)
        try {
            val tasks = (1..254).map { i ->
                val host = "$prefix$i"
                java.util.concurrent.Callable {
                    if (found.get() == null && host != skip) {
                        try {
                            Socket().use { s ->
                                s.connect(InetSocketAddress(host, port), timeoutMs)
                                s.soTimeout = timeoutMs * 2
                                val o = DataOutputStream(s.getOutputStream()); val i2 = DataInputStream(s.getInputStream())
                                val b = JSONObject().put("t", "hello").put("gid", gid).toString().toByteArray()
                                o.writeInt(b.size); o.write(b); o.flush()
                                val n = i2.readInt()
                                if (n in 1..4096) {
                                    val r = ByteArray(n); i2.readFully(r)
                                    if (JSONObject(String(r)).optBoolean("ok")) found.compareAndSet(null, host)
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

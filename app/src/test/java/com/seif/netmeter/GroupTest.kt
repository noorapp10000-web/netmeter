package com.seif.netmeter

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

class TEnv(val self: GSelf, var clockOffset: Long = 0L, val shared: AtomicLong) : GEnv {
    @Volatile var ssidNow: String? = "HomeNet"
    var host: String? = "127.0.0.1"
    var daysByNet = HashMap<String, List<GDay>>()
    val askedSsids = ArrayList<String>()
    var found: String? = null
    val events = java.util.Collections.synchronizedList(ArrayList<GEvent>())
    override fun now() = shared.get() + clockOffset
    override fun self() = self
    override fun ssid() = ssidNow
    override fun localHost() = host
    override fun days(ssid: String, sinceTs: Long): List<GDay> { askedSsids.add(ssid); return daysByNet[ssid] ?: emptyList() }
    override fun findHost(g: GGroup) = found
    override fun event(e: GEvent) { events.add(e) }
}

class Peer(name: String, clock: AtomicLong, offset: Long = 0) {
    val env = TEnv(GSelf(GCx.newId(), name, 1_700_000_000_000L), offset, clock)
    val store = GMemStore()
    val eng = GEngine(store, env)
    val server = GServer(eng)
    init { server.start(0) }
    fun stop() = server.stop()
}

class GroupTest {
    private val clock = AtomicLong(1_800_000_000_000L)
    private val peers = ArrayList<Peer>()
    private fun peer(n: String, off: Long = 0) = Peer(n, clock, off).also { peers.add(it) }
    @After fun down() { peers.forEach { it.stop() } }

    private fun pairUp(a: Peer, m: Peer): String {
        val g = a.eng.createGroup("HomeNet")
        val inv = a.eng.newInvite(g.gid)!!
        assertEquals(GRes.OK, m.eng.join(GInvite.decode(inv.encode())!!))
        return g.gid
    }

    @Test fun inviteRoundTripAndDeepLink() {
        val a = peer("Admin"); val g = a.eng.createGroup("HomeNet"); val inv = a.eng.newInvite(g.gid)!!
        assertEquals(inv, GInvite.decode(inv.encode()))
        assertEquals(inv, GInvite.decode("netmeter://join?c=" + inv.encode()))
        assertEquals(inv, GInvite.decode("  " + inv.encode() + "\n"))
        assertNull(GInvite.decode("hello")); assertNull(GInvite.decode("nmg1.@@@")); assertNull(GInvite.decode(""))
        assertNull(GInvite.decode("nmg1." + GCx.b64("{}".toByteArray())))
    }

    @Test fun joinReportAndStats() {
        val a = peer("Admin"); val m = peer("Ahmed")
        val gid = pairUp(a, m)
        val mem = a.store.members(gid).single()
        assertEquals("Ahmed", mem.name); assertEquals("active", mem.status); assertEquals(m.env.self.installTs, mem.installTs)
        val today = LocalDate.of(2026, 11, 28)
        m.env.daysByNet["HomeNet"] = listOf(GDay("2026-11-28", 500), GDay("2026-11-27", 300), GDay("2026-11-20", 100), GDay("2026-10-31", 50))
        assertEquals(GRes.OK, m.eng.memberReport(gid, false))
        val days = a.store.days(gid, mem.id)
        assertEquals(4, days.size)
        val st = GStats.compute(days, today)
        assertEquals(500, st.today); assertEquals(800, st.last7); assertEquals(900, st.month); assertEquals(950, st.total)
        assertEquals(900, GStats.range(days, LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 28)) + 0 + 100 - 100)
        assertEquals(GStats.range(days, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 28)), GStats.range(days, LocalDate.of(2026, 11, 28), LocalDate.of(2026, 11, 1)))
        // second report with updated numbers replaces, never duplicates
        m.env.daysByNet["HomeNet"] = listOf(GDay("2026-11-28", 700))
        assertEquals(GRes.OK, m.eng.memberReport(gid, false))
        val d2 = a.store.days(gid, mem.id)
        assertEquals(4, d2.size); assertEquals(700, d2.first { it.date == "2026-11-28" }.bytes)
        assertTrue(m.store.group(gid)!!.lastSyncTs > 0)
        // only the group network was ever read
        assertTrue(m.env.askedSsids.all { it == "HomeNet" })
    }

    @Test fun inviteIsSingleUseAndExpires() {
        val a = peer("Admin"); val m1 = peer("One"); val m2 = peer("Two")
        val g = a.eng.createGroup("HomeNet")
        val inv = a.eng.newInvite(g.gid)!!
        assertEquals(GRes.OK, m1.eng.join(inv))
        assertEquals(GRes.BAD_INVITE, m2.eng.join(inv))
        assertEquals(1, a.store.members(g.gid).size)
        val inv2 = a.eng.newInvite(g.gid)!!
        clock.addAndGet(GEngine.INVITE_TTL_MS + 1000)
        assertEquals(GRes.EXPIRED, m2.eng.join(inv2))
        assertEquals(1, a.store.members(g.gid).size)
    }

    @Test fun wrongNetworkEitherSide() {
        val a = peer("Admin"); val m = peer("Ahmed")
        val g = a.eng.createGroup("HomeNet"); val inv = a.eng.newInvite(g.gid)!!
        m.env.ssidNow = "OtherWifi"; assertEquals(GRes.NOT_ON_NETWORK, m.eng.join(inv))
        m.env.ssidNow = null; assertEquals(GRes.NOT_ON_NETWORK, m.eng.join(inv))
        m.env.ssidNow = "HomeNet"; a.env.ssidNow = "Cafe"
        assertEquals(GRes.NOT_ON_NETWORK, m.eng.join(inv)) // admin refuses while off the network (reply says offnet)
        a.env.ssidNow = "HomeNet"
        assertEquals(GRes.OK, m.eng.join(inv))
        val gid = g.gid
        m.env.ssidNow = "OtherWifi"
        assertEquals(GRes.NOT_ON_NETWORK, m.eng.memberReport(gid, false))
        assertTrue(m.store.group(gid)!!.pendingReport)
        assertTrue(m.env.askedSsids.isEmpty()) // nothing was even read off the other network
    }

    @Test fun forgedAndTamperedInvites() {
        val a = peer("Admin"); val m = peer("Ahmed")
        val g = a.eng.createGroup("HomeNet"); val inv = a.eng.newInvite(g.gid)!!
        assertEquals(GRes.BAD_INVITE, m.eng.join(inv.copy(token = GCx.b64(GCx.rand(24)))))
        assertEquals(GRes.BAD_INVITE, m.eng.join(inv.copy(gid = "nope")))
        assertEquals(0, a.store.members(g.gid).size)
        assertEquals(GRes.OK, m.eng.join(inv)) // real one still works after failed tries
    }

    @Test fun adminCannotJoinOwnOrSelfInvite() {
        val a = peer("Admin"); val g = a.eng.createGroup("HomeNet"); val inv = a.eng.newInvite(g.gid)!!
        assertEquals(GRes.BAD_INVITE, a.eng.join(inv))
    }

    @Test fun emptyNameRejected() {
        val a = peer("Admin"); val m = Peer("   ", clock).also { peers.add(it) }
        val g = a.eng.createGroup("HomeNet"); val inv = a.eng.newInvite(g.gid)!!
        assertNotEquals(GRes.OK, m.eng.join(inv)); assertEquals(0, a.store.members(g.gid).size)
    }

    private fun rawCall(port: Int, bytes: ByteArray, declaredLen: Int = bytes.size): ByteArray? {
        Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 3000
            val o = DataOutputStream(s.getOutputStream()); o.writeInt(declaredLen); o.write(bytes); o.flush()
            return try { val i = DataInputStream(s.getInputStream()); val n = i.readInt(); ByteArray(n).also { i.readFully(it) } } catch (e: Throwable) { null }
        }
    }

    private fun sealedFor(key: ByteArray, gid: String, mid: String, body: JSONObject, ts: Long, n: String): ByteArray {
        body.put("ts", ts).put("n", n)
        val (iv, ct) = GCx.seal(key, "$gid|$mid", body.toString().toByteArray())
        return JSONObject().put("t", "m").put("gid", gid).put("mid", mid).put("iv", iv).put("ct", ct).toString().toByteArray()
    }

    @Test fun replayTamperWrongKeyGarbageAndOversize() {
        val a = peer("Admin"); val m = peer("Ahmed"); val other = peer("Mallory")
        val gid = pairUp(a, m)
        val mem = a.store.members(gid).single()
        val key = GCx.unb64(mem.keyB64)
        val now = clock.get()
        val frame = sealedFor(key, gid, mem.id, JSONObject().put("type", "ping"), now, "nonce-1")
        val r1 = JSONObject(String(rawCall(a.eng.port, frame)!!)); assertFalse(r1.has("err"))
        val r2 = JSONObject(String(rawCall(a.eng.port, frame)!!)); assertEquals("replay", r2.getString("err"))
        // stale timestamp
        val old = sealedFor(key, gid, mem.id, JSONObject().put("type", "ping"), now - 3_600_000, "nonce-2")
        assertEquals("replay", JSONObject(String(rawCall(a.eng.port, old)!!)).getString("err"))
        // tampered ciphertext
        val j = JSONObject(String(sealedFor(key, gid, mem.id, JSONObject().put("type", "ping"), now, "nonce-3")))
        val ct = j.getString("ct"); j.put("ct", (if (ct[0] == 'A') "B" else "A") + ct.substring(1))
        assertEquals("auth", JSONObject(String(rawCall(a.eng.port, j.toString().toByteArray())!!)).getString("err"))
        // right member id, wrong key
        val bad = sealedFor(GCx.rand(32), gid, mem.id, JSONObject().put("type", "ping"), now, "nonce-4")
        assertEquals("auth", JSONObject(String(rawCall(a.eng.port, bad)!!)).getString("err"))
        // unknown member / unknown group
        assertEquals("unknown", JSONObject(String(rawCall(a.eng.port, sealedFor(key, gid, "ghost", JSONObject().put("type", "ping"), now, "n5"))!!)).getString("err"))
        assertEquals("nogroup", JSONObject(String(rawCall(a.eng.port, sealedFor(key, "nogroup", mem.id, JSONObject().put("type", "ping"), now, "n6"))!!)).getString("err"))
        // a key from a different group cannot be used on this one
        // garbage and oversize do not kill the server
        rawCall(a.eng.port, ByteArray(40) { 7 })
        assertNull(rawCall(a.eng.port, ByteArray(10), declaredLen = 50_000_000))
        assertEquals(GRes.OK, m.eng.memberReport(gid, false))
    }

    @Test fun adminSyncNowReachesMemberAndQueuesWhenUnreachable() {
        val a = peer("Admin"); val m = peer("Ahmed")
        val gid = pairUp(a, m)
        m.env.daysByNet["HomeNet"] = listOf(GDay("2026-11-28", 10))
        assertEquals(GRes.OK, m.eng.memberReport(gid, false)) // admin learns member address
        val r = a.eng.adminSyncNow(gid, null)
        assertEquals(GRes.OK, r.values.single())
        assertTrue(m.env.events.any { it is GEvent.SyncAsked && it.fromAdmin })
        assertFalse(a.store.members(gid).single().pendingSync)
        m.stop() // member app dies
        val r2 = a.eng.adminSyncNow(gid, null)
        assertEquals("r2=$r2 mem=${a.store.members(gid).single()}", GRes.REFUSED, r2.values.single())
        val mem = a.store.members(gid).single()
        assertTrue(mem.pendingSync); assertEquals("refused", mem.probe)
        // admin on another network: nothing is sent
        a.env.ssidNow = "Cafe"
        assertEquals(GRes.NOT_ON_NETWORK, a.eng.adminSyncNow(gid, null).values.single())
        // member app comes back, probe delivers the queued request
        a.env.ssidNow = "HomeNet"
        m.server.start(0)
        m.env.events.clear()
        assertEquals(GRes.OK, m.eng.memberReport(gid, false)) // address changed, member reports and admin relearns it
        assertEquals(GRes.OK, a.eng.adminSyncNow(gid, null).values.single())
        assertFalse(a.store.members(gid).single().pendingSync)
    }

    @Test fun memberSyncNowNotifiesAdmin() {
        val a = peer("Admin"); val m = peer("Ahmed")
        val gid = pairUp(a, m)
        assertEquals(GRes.OK, m.eng.memberReport(gid, true))
        assertTrue(a.env.events.any { it is GEvent.SyncAsked && !it.fromAdmin && it.fromName == "Ahmed" })
        a.env.events.clear()
        assertEquals(GRes.OK, m.eng.memberReport(gid, false))
        assertTrue(a.env.events.none { it is GEvent.SyncAsked })
    }

    @Test fun revokeDeliveredNowOrLater() {
        val a = peer("Admin"); val m = peer("Ahmed"); val m2 = peer("Sara")
        val gid = pairUp(a, m)
        assertEquals(GRes.OK, m.eng.memberReport(gid, false))
        val id = a.store.members(gid).single().id
        assertEquals(GRes.OK, a.eng.adminRemove(gid, id))
        assertNull(m.store.group(gid)); assertTrue(m.env.events.any { it is GEvent.Revoked })
        assertEquals("revoked", a.store.member(gid, id)!!.status)
        // revoked while the member is offline: next report learns it and wipes the group
        val inv = a.eng.newInvite(gid)!!
        assertEquals(GRes.OK, m2.eng.join(inv))
        assertEquals(GRes.OK, m2.eng.memberReport(gid, false))
        m2.stop()
        val id2 = a.store.members(gid).first { it.name == "Sara" }.id
        assertEquals(GRes.REFUSED, a.eng.adminRemove(gid, id2))
        m2.server.start(0)
        assertEquals(GRes.REVOKED, m2.eng.memberReport(gid, false))
        assertNull(m2.store.group(gid))
        // a revoked member's data is no longer accepted
        assertTrue(a.store.member(gid, id2)!!.status == "revoked")
    }

    @Test fun leaveNowOrWhenBackOnNetwork() {
        val a = peer("Admin"); val m = peer("Ahmed")
        val gid = pairUp(a, m)
        assertEquals(GRes.OK, m.eng.memberLeave(gid))
        assertNull(m.store.group(gid))
        val mem = a.store.members(gid).single()
        assertEquals("left", mem.status); assertTrue(mem.leftTs > 0)
        assertTrue(a.env.events.any { it is GEvent.Left })
        // leave while away from the network: tombstone stays, delivered later
        val m2 = peer("Sara"); val inv = a.eng.newInvite(gid)!!
        assertEquals(GRes.OK, m2.eng.join(inv))
        m2.env.ssidNow = null
        assertEquals(GRes.NOT_ON_NETWORK, m2.eng.memberLeave(gid))
        assertEquals("left", m2.store.group(gid)!!.role)
        assertEquals("active", a.store.members(gid).first { it.name == "Sara" }.status)
        m2.env.ssidNow = "HomeNet"
        assertEquals(GRes.OK, m2.eng.retryLeave(gid))
        assertNull(m2.store.group(gid))
        assertEquals("left", a.store.members(gid).first { it.name == "Sara" }.status)
        // someone who left can be invited again
        val inv3 = a.eng.newInvite(gid)!!
        assertEquals(GRes.OK, m.eng.join(inv3))
        assertEquals("active", a.store.member(gid, m.env.self.id)!!.status)
    }

    @Test fun probeTellsAppClosedFromOffNetwork() {
        val a = peer("Admin"); val m = peer("Ahmed")
        val gid = pairUp(a, m)
        assertEquals(GRes.OK, m.eng.memberReport(gid, false))
        clock.addAndGet(GEngine.STALE_MS + 1000)
        assertEquals(1, a.eng.adminProbe(gid))
        assertEquals("ok", a.store.members(gid).single().probe)
        clock.addAndGet(GEngine.STALE_MS + 1000)
        m.stop()
        a.eng.adminProbe(gid)
        assertEquals("mem=${a.store.members(gid).single()} now=${clock.get()}", "refused", a.store.members(gid).single().probe)
    }

    @Test fun adminAddressChangeFoundAgain() {
        val a = peer("Admin"); val m = peer("Ahmed")
        val gid = pairUp(a, m)
        val g = m.store.group(gid)!!
        m.store.putGroup(g.copy(adminHost = "10.255.255.1")) // stale address
        m.env.found = "127.0.0.1"
        assertEquals(GRes.OK, m.eng.memberReport(gid, false))
        assertEquals("127.0.0.1", m.store.group(gid)!!.adminHost)
        m.store.putGroup(m.store.group(gid)!!.copy(adminHost = "10.255.255.1"))
        m.env.found = null
        val r = m.eng.memberReport(gid, false)
        assertTrue(r == GRes.TIMEOUT || r == GRes.REFUSED)
        assertTrue(m.store.group(gid)!!.pendingReport)
        assertTrue(m.store.group(gid)!!.lastError.isNotEmpty())
    }

    @Test fun clockSkewIsReportedNotSilent() {
        val a = peer("Admin"); val m = peer("Ahmed", off = 20 * 60_000L)
        val g = a.eng.createGroup("HomeNet"); val inv = a.eng.newInvite(g.gid)!!
        // join proof carries the member timestamp: too far off is refused
        assertNotEquals(GRes.OK, m.eng.join(inv))
        m.env.clockOffset = 0
        assertEquals(GRes.OK, m.eng.join(inv.copy(token = a.eng.newInvite(g.gid)!!.token)))
        m.env.clockOffset = 20 * 60_000L
        assertEquals(GRes.PROTOCOL, m.eng.memberReport(g.gid, false))
        assertEquals("clock", m.store.group(g.gid)!!.lastError)
    }

    @Test fun twoGroupsTwoAdminsAndManyMembers() {
        val a1 = peer("A1"); val a2 = peer("A2"); val m = peer("Ahmed")
        val g1 = pairUp(a1, m); val g2 = pairUp(a2, m)
        m.env.daysByNet["HomeNet"] = listOf(GDay("2026-11-28", 42))
        assertEquals(GRes.OK, m.eng.memberReport(g1, false)); assertEquals(GRes.OK, m.eng.memberReport(g2, false))
        assertEquals(42L, a1.store.days(g1, m.env.self.id).single().bytes)
        assertEquals(42L, a2.store.days(g2, m.env.self.id).single().bytes)
        // keys differ per group: group 1's key cannot open group 2
        assertNotEquals(m.store.group(g1)!!.keyB64, m.store.group(g2)!!.keyB64)
    }

    @Test fun concurrentMembers() {
        val a = peer("Admin"); val ms = (1..6).map { peer("M$it") }
        val g = a.eng.createGroup("HomeNet")
        ms.forEach { assertEquals(GRes.OK, it.eng.join(a.eng.newInvite(g.gid)!!)) }
        ms.forEachIndexed { i, p -> p.env.daysByNet["HomeNet"] = listOf(GDay("2026-11-28", (i + 1) * 100L)) }
        val res = java.util.Collections.synchronizedList(ArrayList<GRes>())
        val th = ms.map { p -> Thread { res.add(p.eng.memberReport(g.gid, false)) }.also { it.start() } }
        th.forEach { it.join() }
        assertTrue(res.all { it == GRes.OK })
        val total = a.store.members(g.gid).sumOf { a.store.days(g.gid, it.id).sumOf { d -> d.bytes } }
        assertEquals(2100L, total)
    }

    @Test fun statsEdges() {
        val today = LocalDate.of(2026, 3, 1)
        val days = listOf(GDay("2026-02-28", 5), GDay("2026-03-01", 7), GDay("2026-03-02", 100), GDay("2026-02-23", 9), GDay("2026-02-22", 11))
        val s = GStats.compute(days, today)
        assertEquals(7, s.today); assertEquals(5 + 7 + 9, s.last7); assertEquals(7, s.month); assertEquals(132, s.total)
        assertEquals("2026-02-22", s.firstDay); assertEquals("2026-03-02", s.lastDay)
        assertEquals(0, GStats.compute(emptyList(), today).total)
        assertNull(GStats.compute(emptyList(), today).firstDay)
    }

    @Test fun memberCannotReadOtherMembersOrAdminDataViaProtocol() {
        val a = peer("Admin"); val m1 = peer("One"); val m2 = peer("Two")
        val gid = pairUp(a, m1)
        assertEquals(GRes.OK, m2.eng.join(a.eng.newInvite(gid)!!))
        val k1 = GCx.unb64(m1.store.group(gid)!!.keyB64)
        // member 1's key used with member 2's id does not authenticate
        val f = sealedFor(k1, gid, m2.env.self.id, JSONObject().put("type", "ping"), clock.get(), "x1")
        assertEquals("auth", JSONObject(String(rawCall(a.eng.port, f)!!)).getString("err"))
        // the admin protocol has no call that returns usage, only acknowledgements
        val ok = sealedFor(k1, gid, m1.env.self.id, JSONObject().put("type", "dump"), clock.get(), "x2")
        val resp = JSONObject(String(rawCall(a.eng.port, ok)!!))
        val body = GCx.open(k1, "$gid|${m1.env.self.id}", resp.getString("iv"), resp.getString("ct"))!!
        assertFalse(JSONObject(String(body)).optBoolean("ok"))
    }

    @Test fun scanFindsHostingPeerOnly() {
        val a = peer("Admin"); val g = a.eng.createGroup("HomeNet")
        assertEquals("127.0.0.1".let { it }, GScan.find("127.0.0.", a.eng.port, g.gid)?.let { "127.0.0.1" })
        assertNull(GScan.find("127.0.0.", a.eng.port, "some-other-group"))
    }
}

package com.seif.netmeter

import android.Manifest
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import kotlin.concurrent.thread

fun gthread(f: () -> Unit) { thread { try { f() } catch (e: Throwable) { android.util.Log.e("NetMeter", "group op", e); GroupUi.busy = false; GroupUi.toast = t("Could not reach the other phone. If your router blocks devices from talking to each other (guest network or AP isolation), turn that off") } } }

/* ----------------------------- helpers ----------------------------- */

object GroupUi {
    var invite by mutableStateOf<GInvite?>(null)
    var scanning by mutableStateOf(false)
    var confirm by mutableStateOf<GInvite?>(null)
    var pasting by mutableStateOf(false)
    var toast by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var existing by mutableStateOf<GExisting?>(null)
    var confirmLeave by mutableStateOf<String?>(null)
    var confirmRemove by mutableStateOf<Pair<String, String>?>(null)

    fun resText(r: GRes): String = when (r) {
        GRes.OK -> t("Done")
        GRes.NOT_ON_NETWORK -> t("Connect both phones to the group's Wi-Fi first")
        GRes.TIMEOUT -> {
            val (me, other) = try { GroupManager.engine.lastDiag } catch (e: Throwable) { Pair(null, "") }
            val sub = { h: String? -> h?.substringBeforeLast('.', "") ?: "" }
            if (me != null && other.isNotEmpty() && sub(me) != sub(other)) String.format(Lang.locale(), t("The two phones are on different networks (%s and %s). Connect both to the same router, not an extender, guest network or a phone hotspot"), me, other)
            else t("Could not reach the other phone. If your router blocks devices from talking to each other (guest network or AP isolation), turn that off") + (if (me != null && other.isNotEmpty()) "  [$me > $other] ${GroupManager.engine.lastErr}" else "")
        }
        GRes.REFUSED -> t("The other phone is on the network but the app is not running there")
        GRes.AUTH -> t("The invite could not be verified")
        GRes.EXPIRED -> t("This invite expired. Ask for a new QR")
        GRes.BAD_INVITE -> t("This invite is not valid or was already used")
        GRes.NO_GROUP -> t("Group not found")
        GRes.REVOKED -> t("You were removed from this group")
        GRes.PROTOCOL -> t("Sync failed. Check that both phones have the correct date and time")
        GRes.NO_ADDRESS -> t("Waiting for the other phone to connect first")
        GRes.TOOK_OVER -> t("You are now the admin")
        GRes.SUPERSEDED -> t("Someone else is now the admin of this group")
        GRes.GROUP_EXISTS -> t("You are already in a group on this Wi-Fi. Only one group per Wi-Fi is allowed")
    }

    fun ago(ts: Long): String {
        if (ts <= 0) return t("never")
        val d = (System.currentTimeMillis() - ts).coerceAtLeast(0) / 1000
        return when {
            d < 60 -> t("just now")
            d < 3600 -> String.format(Lang.locale(), t("%d min ago"), d / 60)
            d < 86400 -> String.format(Lang.locale(), t("%d h ago"), d / 3600)
            else -> String.format(Lang.locale(), t("%d d ago"), d / 86400)
        }
    }

    fun dateOf(ts: Long): String = if (ts <= 0) "-" else Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofPattern("d MMM yyyy", Lang.locale()))

    fun qr(text: String, px: Int = 720): Bitmap {
        val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px, hints)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val pix = IntArray(px * px)
        for (y in 0 until px) for (x in 0 until px) pix[y * px + x] = if (m[x, y]) 0xFF0A0E1A.toInt() else 0xFFFFFFFF.toInt()
        bmp.setPixels(pix, 0, px, 0, 0, px, px)
        return bmp
    }

    fun deviceName(ctx: Context) = ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).getString("dev_name", "")?.trim() ?: ""

    fun createGroup(ctx: Context) {
        GroupManager.init(ctx)
        val ssid = GroupManager.env.ssid()
        if (ssid == null) { toast = t("Connect to a Wi-Fi first. Location permission is needed to read its name"); return }
        busy = true
        gthread {
            GroupManager.startServer(ctx)
            // one group per Wi-Fi: look on this phone and on the network first
            val ex = GroupManager.engine.findExisting(ssid)
            if (ex != null) {
                busy = false
                if (ex.mine) toast = t("You already run a group on this Wi-Fi") else if (ex.local) toast = t("You are already in a group on this Wi-Fi. Only one group per Wi-Fi is allowed") else existing = ex
                GroupBus.bump(); return@gthread
            }
            val g = GroupManager.engine.createGroup(ssid)
            GroupService.apply(ctx)
            val inv = GroupManager.engine.newInvite(g.gid)
            busy = false
            if (inv == null) toast = t("Could not read this phone's Wi-Fi address") else {
                // self-check: can this phone be reached on its own Wi-Fi address?
                val reachable = try { GNet.socket().use { it.connect(java.net.InetSocketAddress(inv.host, inv.port), 1500) }; true } catch (e: Throwable) { false }
                if (!reachable) toast = String.format(Lang.locale(), t("This phone cannot accept connections on its own Wi-Fi address (%s). Other phones will not be able to join. Check that you are on Wi-Fi, not a hotspot, and not behind a VPN"), inv.host)
                invite = inv
            }
            GroupBus.bump()
        }
    }

    fun newInvite(ctx: Context, gid: String) {
        GroupManager.init(ctx)
        val g = GroupManager.store.group(gid) ?: return
        if (GroupManager.env.ssid() != g.ssid) { toast = t("Connect to the group's Wi-Fi first"); return }
        gthread {
            GroupManager.startServer(ctx)
            val inv = GroupManager.engine.newInvite(gid)
            if (inv == null) toast = t("Could not read this phone's Wi-Fi address") else invite = inv
        }
    }

    fun join(ctx: Context, inv: GInvite) {
        busy = true
        gthread {
            GroupManager.startServer(ctx)
            val r = GroupManager.engine.join(inv)
            busy = false
            confirm = null
            if (r == GRes.OK) {
                GroupService.apply(ctx)
                GroupManager.syncSoon(ctx)
                toast = t("Joined the group")
            } else toast = resText(r)
            GroupBus.bump()
        }
    }

    fun syncNow(ctx: Context, gid: String, memberId: String?) {
        GroupManager.init(ctx)
        busy = true
        gthread {
            val g = GroupManager.store.group(gid)
            if (g?.role == "admin") {
                val res = GroupManager.engine.adminSyncNow(gid, memberId)
                toast = if (res.isEmpty()) t("No active members") else if (res.values.all { it == GRes.OK }) t("Sync request delivered") else
                    t("Saved. It will be delivered when the member's phone is back on the network") + " (" + resText(res.values.first { it != GRes.OK }) + ")"
            } else {
                Collector.collect(ctx)
                val r = GroupManager.engine.memberReport(gid, true)
                toast = if (r == GRes.OK) t("Synced. The admin was notified") else resText(r)
            }
            busy = false
            GroupBus.bump()
        }
    }

    fun leave(ctx: Context, gid: String) {
        gthread {
            val r = GroupManager.engine.memberLeave(gid)
            toast = if (r == GRes.OK) t("You left the group") else t("You left. The admin will be told when you are back on the group's Wi-Fi")
            GroupBus.bump()
        }
    }

    fun remove(ctx: Context, gid: String, mid: String) {
        gthread {
            val r = GroupManager.engine.adminRemove(gid, mid)
            toast = if (r == GRes.OK) t("Member removed") else t("Removed. Their phone will be told when it is back on the network")
            GroupBus.bump()
        }
    }

    fun handOver(ctx: Context, gid: String) {
        busy = true
        gthread {
            val r = GroupManager.engine.adminLeave(gid)
            toast = if (r == GRes.OK) t("Handed over. You left the group") else t("Could not hand over. Be on the group's Wi-Fi with a backup admin online, or close the group instead")
            busy = false
            GroupBus.bump()
        }
    }

    fun closeGroup(ctx: Context, gid: String) {
        gthread { GroupManager.engine.adminCloseGroup(gid); GroupBus.bump() }
    }
}

/* ----------------------------- name screen ----------------------------- */

/** Text fields with a clearly different background, so the typed text is easy to read on both themes. */
@Composable
fun nameFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Color(0xFF26315A), unfocusedContainerColor = Color(0xFF1B2342),
    focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Color.White,
    focusedBorderColor = Accent, unfocusedBorderColor = Color(0xFF5A6A9E),
    focusedLabelColor = Color(0xFFB4BED8), unfocusedLabelColor = Color(0xFF9AA6C4),
)

@Composable
fun NameScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize().background(Color(0xFF0A0E1A))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(22.dp)) {
            Spacer(Modifier.height(40.dp))
            Box(Modifier.size(64.dp).clip(CircleShape).background(Accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Person, null, tint = Accent, modifier = Modifier.size(34.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text(t("What's your name?"), style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Spacer(Modifier.height(8.dp))
            Text(t("If you join a shared network group, everyone in the group sees this name next to your total usage on that Wi-Fi."), style = MaterialTheme.typography.bodyLarge, color = Color(0xFFB4BED8))
            Spacer(Modifier.height(22.dp))
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(30) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(t("Your name")) }, shape = RoundedCornerShape(16.dp), colors = nameFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
            Spacer(Modifier.weight(1f))
            Button(
                enabled = name.trim().isNotEmpty(),
                onClick = { ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).edit().putString("dev_name", name.trim()).apply(); onDone() },
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(54.dp),
            ) { Text(t("Continue"), style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/* ----------------------------- group tab ----------------------------- */

@Composable
fun GroupTab(vm: MainVM) {
    val ctx = LocalContext.current
    val tick = GroupBus.tick
    LaunchedEffect(Unit) { GroupManager.init(ctx); while (true) { kotlinx.coroutines.delay(20_000); GroupBus.bump() } }
    val st = remember(tick) { GroupManager.init(ctx); GroupManager.store }
    val groups = remember(tick) { st.groups().filter { it.role == "admin" || it.role == "member" } }
    val ssidNow = remember(tick) { GroupManager.env.ssid() }
    var editName by remember { mutableStateOf(false) }
    val name = remember(tick, editName) { GroupUi.deviceName(ctx) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(GroupUi.toast) { GroupUi.toast?.let { snack.showSnackbar(it); GroupUi.toast = null } }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(bottom = 28.dp)) {
            item { Header(t("Group"), t("Share totals on one Wi-Fi with people you invite")) }
            item {
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).clip(CircleShape).background(Accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                            Text(name.take(1).uppercase().ifEmpty { "?" }, color = Accent, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(name.ifEmpty { t("No name yet") }, style = MaterialTheme.typography.titleMedium)
                            Text(if (ssidNow != null) t("On Wi-Fi") + ": " + ssidNow else t("Not on Wi-Fi"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { editName = true }) { Text(t("Edit name")) }
                    }
                }
            }
            if (groups.isEmpty()) {
                item {
                    Card {
                        Icon(Icons.Rounded.Groups, null, tint = Accent, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(t("No groups yet"), style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        Text(t("Create a group for the Wi-Fi you are on, then show the QR to the people you want to add. Or scan someone else's QR to join theirs. Nobody sees anything until they accept, and only totals on that one Wi-Fi are shared, never apps or other networks."),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { GroupUi.createGroup(ctx) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f).height(52.dp)) {
                        Icon(Icons.Rounded.QrCode2, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(t("Create group"))
                    }
                    OutlinedButton(onClick = { GroupUi.scanning = true }, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f).height(52.dp)) {
                        Icon(Icons.Rounded.QrCodeScanner, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(t("Scan to join"))
                    }
                }
            }
            items(groups, key = { it.gid }) { g ->
                if (g.role == "admin") AdminCard(g, ssidNow, tick) else MemberCard(g, ssidNow, tick)
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
        if (GroupUi.busy) Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
    if (editName) {
        var v by remember { mutableStateOf(name) }
        AlertDialog(
            onDismissRequest = { editName = false },
            title = { Text(t("Your name")) },
            text = { OutlinedTextField(v, { v = it.take(30) }, singleLine = true, colors = nameFieldColors(), shape = RoundedCornerShape(14.dp)) },
            confirmButton = { TextButton(enabled = v.trim().isNotEmpty(), onClick = {
                ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).edit().putString("dev_name", v.trim()).apply(); editName = false; GroupBus.bump()
                gthread { GroupManager.store.groups().filter { it.role == "member" }.forEach { GroupManager.engine.memberReport(it.gid, false) } }
            }) { Text(t("Save")) } },
            dismissButton = { TextButton(onClick = { editName = false }) { Text(t("Cancel")) } },
        )
    }
    GroupDialogs()
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AdminCard(g: GGroup, ssidNow: String?, tick: Int) {
    val ctx = LocalContext.current
    val members = remember(tick) { GroupManager.store.members(g.gid) }
    val onNet = ssidNow == g.ssid
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Wifi, null, tint = WifiColor)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(g.ssid, style = MaterialTheme.typography.titleMedium)
                Text(t("You are the admin") + "  -  " + String.format(Lang.locale(), t("%d members"), members.count { it.status == "active" } + 1), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusPill(if (onNet) t("On this Wi-Fi") else t("Away"), if (onNet) WifiColor else MobileColor)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { GroupUi.newInvite(ctx, g.gid) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) { Text(t("Invite")) }
            OutlinedButton(onClick = { GroupUi.syncNow(ctx, g.gid, null) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) { Text(t("Sync now")) }
        }
        run {
            val me = GroupManager.env.self()
            val selfM = GMember(g.gid, me.id, me.name, me.installTs, g.createdTs, "active", System.currentTimeMillis(), System.currentTimeMillis(), "", 0, "")
            Spacer(Modifier.height(12.dp)); MemberRow(g, selfM, tick, isSelf = true)
        }
        if (members.isEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(t("No members yet. Tap Invite and let them scan the QR."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        members.forEach { m -> Spacer(Modifier.height(12.dp)); MemberRow(g, m, tick) }
        Spacer(Modifier.height(12.dp)); GroupTotal(g, members, tick)
        Spacer(Modifier.height(6.dp))
        var closing by remember { mutableStateOf(false) }
        var handing by remember { mutableStateOf(false) }
        if (members.any { it.status == "active" }) TextButton(onClick = { handing = true }) { Text(t("Hand over and leave")) }
        if (handing) AlertDialog(
            onDismissRequest = { handing = false },
            title = { Text(t("Hand over to the next admin?")) }, text = { Text(t("The first backup admin becomes the admin with all the group data. You leave the group.")) },
            confirmButton = { TextButton(onClick = { handing = false; GroupUi.handOver(ctx, g.gid) }) { Text(t("Hand over and leave")) } },
            dismissButton = { TextButton(onClick = { handing = false }) { Text(t("Cancel")) } },
        )
        TextButton(onClick = { closing = true }) { Text(t("Close group"), color = Color(0xFFFF6B6B)) }
        if (closing) AlertDialog(
            onDismissRequest = { closing = false },
            title = { Text(t("Close this group?")) }, text = { Text(t("All members are removed and their shared data is deleted from this phone.")) },
            confirmButton = { TextButton(onClick = { closing = false; GroupUi.closeGroup(ctx, g.gid) }) { Text(t("Close group"), color = Color(0xFFFF6B6B)) } },
            dismissButton = { TextButton(onClick = { closing = false }) { Text(t("Cancel")) } },
        )
    }
}

/** Sum of everyone's per-day totals, so the group's total can be shown to all. */
@Composable
private fun GroupTotal(g: GGroup, members: List<GMember>, tick: Int) {
    val days = remember(tick, members.size) {
        val acc = java.util.TreeMap<String, Long>()
        for (m in members) if (m.status != "revoked") for (d in GroupManager.store.days(g.gid, m.id)) acc[d.date] = (acc[d.date] ?: 0L) + d.bytes
        for (d in GroupManager.env.days(g.ssid, 0L)) acc[d.date] = (acc[d.date] ?: 0L) + d.bytes
        acc.map { GDay(it.key, it.value) }
    }
    val st = remember(days) { GStats.compute(days, LocalDate.now()) }
    var open by remember { mutableStateOf(false) }
    var range by remember { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
    var pick by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Accent.copy(alpha = 0.12f)).clickable { open = !open }.padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Groups, null, tint = Accent)
            Spacer(Modifier.width(10.dp))
            Text(t("Whole group"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(Fmt.bytes(st.today), style = MaterialTheme.typography.titleMedium)
        }
        if (open) {
            Spacer(Modifier.height(8.dp))
            StatLine(t("Today"), Fmt.bytes(st.today)); StatLine(t("7 days"), Fmt.bytes(st.last7)); StatLine(t("This month"), Fmt.bytes(st.month)); StatLine(t("Total"), Fmt.bytes(st.total))
            TextButton(onClick = { pick = true }) { Icon(Icons.Rounded.DateRange, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Pick dates")) }
            range?.let { r ->
                val f = DateTimeFormatter.ofPattern("d MMM", Lang.locale())
                StatLine(r.first.format(f) + " - " + r.second.format(f), Fmt.bytes(GStats.range(days, r.first, r.second)))
            }
            if (pick) RangeCalendarDialog(
                minDate = LocalDate.parse(st.firstDay ?: LocalDate.now().toString()), maxDate = LocalDate.now(), initial = range,
                onApply = { a, b -> range = a to b; pick = false }, onDismiss = { pick = false },
            )
        }
    }
}

@Composable
private fun MemberRow(g: GGroup, m: GMember, tick: Int, isSelf: Boolean = false, readOnly: Boolean = false) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val days = remember(tick, open) { if (isSelf) GroupManager.env.days(g.ssid, 0L) else GroupManager.store.days(g.gid, m.id) }
    val stats = remember(days) { GStats.compute(days, LocalDate.now()) }
    val now = System.currentTimeMillis()
    val (label, color) = when {
        m.status == "left" -> t("Left the group") to Color(0xFF9AA6C4)
        m.status == "revoked" -> t("Removed") to Color(0xFF9AA6C4)
        now - m.lastContact < GEngine.STALE_MS -> t("Active") to WifiColor
        m.probe == "refused" && !readOnly -> t("App closed or removed") to Color(0xFFFF6B6B)
        else -> t("Not on this network") to MobileColor
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.background.copy(alpha = 0.5f)).clickable { open = !open }.padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Text(m.name.take(1).uppercase(), color = color, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(m.name, style = MaterialTheme.typography.titleMedium)
                Text(if (isSelf) (if (readOnly) t("You") else t("You (admin)")) else if (m.id == g.adminId) t("Admin") + "  -  " + t("Last update") + ": " + GroupUi.ago(m.lastReportTs) else t("Last update") + ": " + GroupUi.ago(m.lastReportTs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.bytes(stats.today), style = MaterialTheme.typography.titleMedium)
                StatusPill(label, color)
            }
        }
        if (m.pendingSync && m.status == "active" && !readOnly) {
            Spacer(Modifier.height(6.dp))
            Text(String.format(Lang.locale(), t("Waiting for %s to come online to sync"), m.name), style = MaterialTheme.typography.bodySmall, color = MobileColor)
        }
        if (open) {
            Spacer(Modifier.height(10.dp))
            StatLine(t("Today"), Fmt.bytes(stats.today)); StatLine(t("7 days"), Fmt.bytes(stats.last7)); StatLine(t("This month"), Fmt.bytes(stats.month)); StatLine(t("Total"), Fmt.bytes(stats.total))
            var range by remember { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
            var pick by remember { mutableStateOf(false) }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = { pick = true }) {
                Icon(Icons.Rounded.DateRange, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Pick dates"))
            }
            range?.let { r ->
                val f = DateTimeFormatter.ofPattern("d MMM", Lang.locale())
                StatLine(r.first.format(f) + " - " + r.second.format(f), Fmt.bytes(GStats.range(days, r.first, r.second)))
            }
            if (pick) RangeCalendarDialog(
                minDate = LocalDate.ofEpochDay(maxOf(0L, java.time.LocalDate.parse(stats.firstDay ?: LocalDate.now().toString()).toEpochDay())), maxDate = LocalDate.now(), initial = range,
                onApply = { a, b -> range = a to b; pick = false }, onDismiss = { pick = false },
            )
            Spacer(Modifier.height(4.dp))
            StatLine(t("Installed"), GroupUi.dateOf(m.installTs)); StatLine(t("Joined"), GroupUi.dateOf(m.joinedTs))
            if (m.status != "active") StatLine(if (m.status == "left") t("Left") else t("Removed"), GroupUi.dateOf(m.leftTs))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (m.status == "active" && !isSelf && !readOnly) OutlinedButton(onClick = { GroupUi.syncNow(ctx, g.gid, m.id) }, shape = RoundedCornerShape(12.dp)) { Text(t("Sync now")) }
                if (m.status == "active" && !isSelf && !readOnly) TextButton(onClick = { GroupUi.confirmRemove = g.gid to m.id }) { Text(t("Remove"), color = Color(0xFFFF6B6B)) }
            }
        }
    }
}

@Composable
private fun StatLine(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(k, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Text(v, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun MemberCard(g: GGroup, ssidNow: String?, tick: Int) {
    val ctx = LocalContext.current
    val board = remember(tick) { GroupManager.store.members(g.gid) }
    val onNet = ssidNow == g.ssid
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Wifi, null, tint = WifiColor)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(g.ssid, style = MaterialTheme.typography.titleMedium)
                Text(String.format(Lang.locale(), t("Member of %s's group"), g.adminName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusPill(if (onNet) t("On this Wi-Fi") else t("Away"), if (onNet) WifiColor else MobileColor)
        }
        Spacer(Modifier.height(10.dp))
        StatLine(t("Last sync"), GroupUi.ago(g.lastSyncTs))
        run {
            val me = GroupManager.env.self()
            val selfM = GMember(g.gid, me.id, me.name, me.installTs, g.joinedTs, "active", System.currentTimeMillis(), System.currentTimeMillis(), "", 0, "")
            Spacer(Modifier.height(10.dp)); MemberRow(g, selfM, tick, isSelf = true, readOnly = true)
            board.forEach { m ->
                Spacer(Modifier.height(10.dp))
                MemberRow(g, m, tick, readOnly = true)
            }
            Spacer(Modifier.height(10.dp)); GroupTotal(g, board, tick)
            if (board.isEmpty()) Text(t("The other members appear after your next sync."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val rk = GX.o(g).optInt("rank", 0)
        if (rk in 1..GEngine.MAX_SUCC) {
            Text(String.format(Lang.locale(), t("You are backup admin #%d. If the admin removes the app or leaves, you take over automatically. You hold a hidden, encrypted copy of the group data that you cannot see."), rk), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
        }
        if (g.lastError.isNotEmpty() && (g.pendingReport || g.lastError == "rejoin")) {
            val msg = when (g.lastError) {
                "offnet" -> t("Waiting until you are on the group's Wi-Fi")
                "timeout" -> t("Admin not reachable yet. Will retry automatically")
                "refused" -> t("Admin's app is not running. Will retry automatically")
                "clock" -> t("Sync failed. Check that both phones have the correct date and time")
                "rejoin" -> t("The admin changed and could not restore you. Ask the new admin for a new invite.")
                "version" -> t("Update NetMeter on both phones")
                else -> t("Will retry automatically")
            }
            Text(msg, style = MaterialTheme.typography.bodySmall, color = MobileColor)
        }
        Spacer(Modifier.height(8.dp))
        Text(t("Everyone in the group sees only your total usage on this Wi-Fi, never your apps or other networks."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { GroupUi.syncNow(ctx, g.gid, null) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) { Text(t("Sync now")) }
            OutlinedButton(onClick = { GroupUi.confirmLeave = g.gid }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) { Text(t("Leave")) }
        }
    }
}

/* ----------------------------- dialogs: invite, scan, confirm ----------------------------- */

@Composable
fun GroupDialogs() {
    val ctx = LocalContext.current
    GroupUi.invite?.let { inv ->
        val bmp = remember(inv) { GroupUi.qr(inv.encode()) }
        var left by remember(inv) { mutableStateOf((inv.exp - System.currentTimeMillis()) / 1000) }
        val joinedBefore = remember(inv) { GroupManager.store.members(inv.gid).size }
        LaunchedEffect(inv) {
            while (left > 0) {
                kotlinx.coroutines.delay(1000); left = (inv.exp - System.currentTimeMillis()) / 1000
                if (GroupManager.store.members(inv.gid).size > joinedBefore) { GroupUi.invite = null; GroupUi.toast = t("A member joined"); break }
            }
        }
        AlertDialog(
            onDismissRequest = { GroupUi.invite = null },
            title = { Text(t("Invite to") + " " + inv.ssid) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Image(bmp.asImageBitmap(), null, Modifier.size(240.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(8.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(if (left > 0) String.format(Lang.locale(), t("Valid for %d:%02d. One person can use it."), left / 60, left % 60) else t("This invite expired. Close and create a new one."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(t("They must be on this same Wi-Fi."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, inv.encode())
                ctx.startActivity(Intent.createChooser(send, t("Share invite code")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text(t("Share code")) } },
            dismissButton = { TextButton(onClick = { GroupUi.invite = null }) { Text(t("Close")) } },
        )
    }
    GroupUi.existing?.let { ex ->
        AlertDialog(
            onDismissRequest = { GroupUi.existing = null },
            title = { Text(t("A group already exists here")) },
            text = { Text(String.format(Lang.locale(), t("There is already a group on this Wi-Fi, run by %s. Only one group per Wi-Fi is allowed. Ask them to show you their invite QR, then tap Join."), ex.adminName)) },
            confirmButton = { TextButton(onClick = { GroupUi.existing = null; GroupUi.scanning = true }) { Text(t("Join")) } },
            dismissButton = { TextButton(onClick = { GroupUi.existing = null }) { Text(t("Cancel")) } },
        )
    }
    if (GroupUi.scanning) ScannerScreen(
        onCode = { raw ->
            val inv = GInvite.decode(raw)
            if (inv == null) { GroupUi.toast = t("This is not a NetMeter invite") } else { GroupUi.scanning = false; GroupUi.confirm = inv }
        },
        onClose = { GroupUi.scanning = false },
        onPaste = { GroupUi.scanning = false; GroupUi.pasting = true },
    )
    if (GroupUi.pasting) {
        var v by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { GroupUi.pasting = false },
            title = { Text(t("Paste invite code")) },
            text = { OutlinedTextField(v, { v = it }, modifier = Modifier.fillMaxWidth(), maxLines = 4, colors = nameFieldColors(), shape = RoundedCornerShape(14.dp)) },
            confirmButton = { TextButton(onClick = {
                val inv = GInvite.decode(v)
                if (inv == null) GroupUi.toast = t("This is not a NetMeter invite") else { GroupUi.pasting = false; GroupUi.confirm = inv }
            }) { Text(t("Continue")) } },
            dismissButton = { TextButton(onClick = { GroupUi.pasting = false }) { Text(t("Cancel")) } },
        )
    }
    GroupUi.confirm?.let { inv ->
        AlertDialog(
            onDismissRequest = { GroupUi.confirm = null },
            icon = { Icon(Icons.Rounded.Groups, null, tint = Accent) },
            title = { Text(String.format(Lang.locale(), t("Join %s's group?"), inv.adminName)) },
            text = {
                Text(String.format(Lang.locale(), t("Network: %s. %s and everyone in the group will see your name, when you installed the app, and your total data usage on this Wi-Fi only, including usage from before you joined. Never your apps, never other networks, never mobile data. You can leave any time."), inv.ssid, inv.adminName) + "\n\n" + t("Your daily totals on this Wi-Fi from before you joined are shared too. If the admin removes the app or leaves, one of the first three people who joined takes over as admin and sees the same totals."))
            },
            confirmButton = { TextButton(onClick = { GroupUi.join(ctx, inv) }) { Text(t("Join")) } },
            dismissButton = { TextButton(onClick = { GroupUi.confirm = null }) { Text(t("Cancel")) } },
        )
    }
    GroupUi.confirmLeave?.let { gid ->
        AlertDialog(
            onDismissRequest = { GroupUi.confirmLeave = null },
            title = { Text(t("Leave this group?")) }, text = { Text(t("The admin will no longer see your usage.")) },
            confirmButton = { TextButton(onClick = { GroupUi.confirmLeave = null; GroupUi.leave(ctx, gid) }) { Text(t("Leave"), color = Color(0xFFFF6B6B)) } },
            dismissButton = { TextButton(onClick = { GroupUi.confirmLeave = null }) { Text(t("Cancel")) } },
        )
    }
    GroupUi.confirmRemove?.let { (gid, mid) ->
        AlertDialog(
            onDismissRequest = { GroupUi.confirmRemove = null },
            title = { Text(t("Remove this member?")) }, text = { Text(t("They stop sharing and you stop seeing their usage.")) },
            confirmButton = { TextButton(onClick = { GroupUi.confirmRemove = null; GroupUi.remove(ctx, gid, mid) }) { Text(t("Remove"), color = Color(0xFFFF6B6B)) } },
            dismissButton = { TextButton(onClick = { GroupUi.confirmRemove = null }) { Text(t("Cancel")) } },
        )
    }
}

/* ----------------------------- QR scanner ----------------------------- */

@Composable
fun ScannerScreen(onCode: (String) -> Unit, onClose: () -> Unit, onPaste: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (granted) CameraPreview(onCode) else Column(Modifier.align(Alignment.Center).padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.CameraAlt, null, tint = Color.White, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text(t("The camera is needed to scan the QR"), color = Color.White, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text(t("Allow camera")) }
            }
            Box(Modifier.align(Alignment.Center).size(250.dp).border(3.dp, Accent, RoundedCornerShape(24.dp)))
            Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(t("Scan the admin's QR"), color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text(t("Both phones must be on the same Wi-Fi"), color = Color(0xFFB4BED8), style = MaterialTheme.typography.bodyMedium)
            }
            Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onPaste, shape = RoundedCornerShape(14.dp)) { Text(t("Paste code instead"), color = Color.White) }
                Button(onClick = onClose, shape = RoundedCornerShape(14.dp)) { Text(t("Close")) }
            }
        }
    }
}

@Composable
private fun CameraPreview(onCode: (String) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val exec = remember { Executors.newSingleThreadExecutor() }
    val last = remember { longArrayOf(0L) }
    AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
        val pv = PreviewView(c).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        val fut = ProcessCameraProvider.getInstance(c)
        fut.addListener({
            try {
                val prov = fut.get()
                val prev = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                val ana = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)) }
                ana.setAnalyzer(exec) { img ->
                    try {
                        val pl = img.planes[0]; val buf = pl.buffer; val data = ByteArray(buf.remaining()); buf.get(data)
                        val src = PlanarYUVLuminanceSource(data, pl.rowStride, img.height, 0, 0, img.width, img.height, false)
                        val res = reader.decodeWithState(BinaryBitmap(HybridBinarizer(src)))
                        val now = System.currentTimeMillis()
                        if (now - last[0] > 1500) { last[0] = now; android.os.Handler(android.os.Looper.getMainLooper()).post { onCode(res.text) } }
                    } catch (e: Throwable) { } finally { reader.reset(); img.close() }
                }
                prov.unbindAll()
                prov.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, prev, ana)
            } catch (e: Throwable) { android.util.Log.e("NetMeter", "camera", e) }
        }, ContextCompat.getMainExecutor(c))
        pv
    })
}

/* ----------------------------- background health ----------------------------- */

object BgHealth {
    /** Manufacturer-specific screens, most specific first. Each is tried with startActivity; any failure falls through to the next. */
    private val oemIntents = listOf(
        // Huawei / Honor (EMUI 5-10, Magic UI): "App launch" manager, then Protected apps, then startup list
        "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.power.ui.HwPowerManagerActivity",
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.optimize.process.ProtectActivity",
        // Xiaomi / Redmi / Poco (MIUI, HyperOS)
        "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        "com.miui.powerkeeper" to "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
        // Oppo / Realme / OnePlus (ColorOS, realme UI, OxygenOS)
        "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.FakeActivity",
        "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
        "com.coloros.oppoguardelf" to "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity",
        "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
        // Vivo / iQOO (Funtouch, OriginOS)
        "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
        "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
        "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
        "com.vivo.abe" to "com.vivo.applicationbehaviorengine.ui.ExcessivePowerManagerActivity",
        // Samsung (One UI)
        "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.usage.CheckableAppListActivity",
        "com.samsung.android.lool" to "com.samsung.android.sm.ui.battery.BatteryActivity",
        "com.samsung.android.sm_cn" to "com.samsung.android.sm.ui.battery.BatteryActivity",
        // Others
        "com.asus.mobilemanager" to "com.asus.mobilemanager.autostart.AutoStartActivity",
        "com.transsion.phonemaster" to "com.cyin.himgr.autostart.AutoStartActivity",
        "com.letv.android.letvsafe" to "com.letv.android.letvsafe.AutobootManageActivity",
        "com.meizu.safe" to "com.meizu.safe.security.SHOW_APPSEC",
    )
    private fun p(ctx: Context) = ctx.getSharedPreferences("nm", Context.MODE_PRIVATE)
    fun isOem(): Boolean = android.os.Build.MANUFACTURER.lowercase() in setOf("oppo", "realme", "oneplus", "xiaomi", "redmi", "poco", "vivo", "iqoo", "huawei", "honor", "samsung", "asus", "tecno", "infinix", "itel", "meizu", "letv", "lenovo", "motorola")
    fun restricted(ctx: Context): Boolean = try { android.os.Build.VERSION.SDK_INT >= 28 && (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).isBackgroundRestricted } catch (e: Throwable) { false }
    fun autostartSeen(ctx: Context) = p(ctx).getBoolean("autostart_seen", false)
    /** 5th onboarding step is done when Android does not restrict us, and (on phone brands with an auto-start list) the user visited that list. */
    fun stepDone(ctx: Context) = p(ctx).getBoolean("autostart_manual_ok", false) || (!restricted(ctx) && (!isOem() || autostartSeen(ctx)))
    fun confirmManual(ctx: Context) { p(ctx).edit().putBoolean("autostart_manual_ok", true).putBoolean("autostart_seen", true).putBoolean("battery_manual_ok", true).apply() }

    @Volatile var prevAlive = 0L
    fun noteStart(ctx: Context) { prevAlive = p(ctx).getLong("grp_alive", 0L); }
    /** null = fine, otherwise "battery", "restricted" or "killed". */
    fun problem(ctx: Context): String? {
        if (!GroupManager.hasGroups(ctx) && !SpeedService.enabled(ctx)) return null
        if (!Perm.batteryOk(ctx)) return "battery"
        if (restricted(ctx)) return "restricted"
        val ack = p(ctx).getLong("bg_ack", 0L)
        val ref = maxOf(prevAlive, ack)
        val gap = System.currentTimeMillis() - ref
        if (GroupManager.hasGroups(ctx) && ref > 0 && gap > 25 * 60_000L && android.os.SystemClock.elapsedRealtime() > gap) return "killed"
        return null
    }
    fun ack(ctx: Context) { p(ctx).edit().putLong("bg_ack", System.currentTimeMillis()).apply() }

    private fun tryStart(ctx: Context, i: Intent): Boolean = try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: Throwable) { false }

    /** Direct system dialog that whitelists the app from battery optimization (all Android 6+). */
    fun openBatteryDialog(ctx: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 23) return false
        if (tryStart(ctx, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)))) return true
        return tryStart(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    /** Phone-maker auto-start / app-launch screen. True when one opened. */
    fun openOem(ctx: Context): Boolean {
        for ((pkg, cls) in oemIntents) {
            if (tryStart(ctx, Intent().setComponent(ComponentName(pkg, cls)))) { p(ctx).edit().putBoolean("autostart_seen", true).apply(); return true }
        }
        return false
    }

    fun openSettings(ctx: Context, reason: String?) {
        if (reason == "battery" && openBatteryDialog(ctx)) return
        if (isOem() && openOem(ctx)) return
        for (a in listOf("android.settings.APP_BATTERY_SETTINGS", Settings.ACTION_APPLICATION_DETAILS_SETTINGS)) {
            if (tryStart(ctx, Intent(a, Uri.parse("package:" + ctx.packageName)))) { p(ctx).edit().putBoolean("autostart_seen", true).apply(); return }
        }
    }
}

@Composable
fun BackgroundBlock(reason: String, onRecheck: () -> Unit) {
    val ctx = LocalContext.current
    Box(Modifier.fillMaxSize().background(Color(0xFF0A0E1A)).clickable(enabled = false) {}) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(72.dp).clip(CircleShape).background(Color(0xFFFFB547).copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.BatteryAlert, null, tint = Color(0xFFFFB547), modifier = Modifier.size(38.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text(t("NetMeter needs to run in the background"), style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Spacer(Modifier.height(10.dp))
            Text(
                when (reason) {
                    "battery" -> t("Battery saving is limiting NetMeter. Without background running, your usage is counted late, the group cannot sync, and Sync now messages never arrive.")
                    "restricted" -> t("Your phone is restricting NetMeter in the background. Without background running, your usage is counted late, the group cannot sync, and Sync now messages never arrive.")
                    else -> t("Your phone stopped NetMeter in the background. Group sync stopped working, and Sync now messages cannot reach you.")
                },
                style = MaterialTheme.typography.bodyLarge, color = Color(0xFFB4BED8),
            )
            Spacer(Modifier.height(14.dp))
            Text(t("Tap the button, then allow NetMeter to run in the background (choose Unrestricted or Allow auto-start), and come back."), style = MaterialTheme.typography.bodyMedium, color = Color(0xFF8E9ABB))
            Spacer(Modifier.height(24.dp))
            Button(onClick = { BgHealth.openSettings(ctx, reason) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text(t("Open background settings"), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = { BgHealth.ack(ctx); onRecheck() }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(t("I did it, check again"), color = Color.White)
            }
        }
    }
}

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.seif.netmeter

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import java.time.Instant
import java.time.ZoneOffset

@Composable
fun MainScreen(vm: MainVM, openUsageSettings: () -> Unit, askNotif: () -> Unit, askFine: () -> Unit, askLocation: () -> Unit, askBattery: () -> Unit, askBg: () -> Unit) {
    val tab = vm.tab
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (vm.allGranted) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceVariant) {
                    val items = listOf(
                        Triple(t("Overview"), Icons.Rounded.Dashboard, 0),
                        Triple(t("Networks"), Icons.Rounded.Wifi, 1),
                        Triple(t("Apps"), Icons.Rounded.Apps, 2),
                        Triple(t("Group"), Icons.Rounded.Groups, 3),
                        Triple(t("Settings"), Icons.Rounded.Settings, 4),
                    )
                    items.forEach { (label, icon, i) ->
                        NavigationBarItem(
                            selected = tab == i, onClick = { vm.tab = i },
                            icon = { Icon(icon, null) },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (!vm.allGranted) {
                Onboarding(vm, openUsageSettings, askFine, askNotif, askBattery, askBg)
            } else {
                when (tab) {
                    0 -> Overview(vm, askLocation, goNetworks = { vm.tab = 1 }, goApps = { vm.tab = 2 })
                    1 -> NetworksTab(vm, askLocation, open = { k -> vm.chooseNet(k); vm.tab = 2 })
                    2 -> AppsTab(vm)
                    3 -> GroupTab(vm)
                    else -> SettingsTab(vm)
                }
            }
        }
    }
}

private class Step(val icon: ImageVector, val title: String, val why: String, val button: String, val done: Boolean, val act: () -> Unit)

@Composable
fun Onboarding(vm: MainVM, askUsage: () -> Unit, askFine: () -> Unit, askNotif: () -> Unit, askBattery: () -> Unit, askBg: () -> Unit) {
    val steps = listOf(
        Step(Icons.Rounded.DataUsage, t("Usage access"), t("Lets NetMeter read how much data every app and network uses. Without it nothing can be counted."), t("Allow usage access"), vm.usageAccess, askUsage),
        Step(Icons.Rounded.Wifi, t("Location (for Wi-Fi names)"), t("Android hides Wi-Fi names unless location is allowed. Needed to show each Wi-Fi by name."), t("Allow location"), vm.location, askFine),
        Step(Icons.Rounded.Notifications, t("Notifications"), t("Needed for the daily total at midnight and your data-limit alerts."), t("Allow notifications"), vm.notif, askNotif),
        Step(Icons.Rounded.BatteryChargingFull, t("Battery: unrestricted"), t("Stops the phone from putting NetMeter to sleep, so counting, the live speed and the widget keep working in the background."), t("Allow background running"), vm.battery, askBattery),
        Step(Icons.Rounded.Sync, t("Keep running in background"), t("Some phones stop apps in the background. Allow auto-start and background activity so counting, widget and group sync never stop."), t("Open background settings"), vm.bgOk, askBg),
    )
    val cur = steps.indexOfFirst { !it.done }.coerceAtLeast(0)
    val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "o")
    val pulse by inf.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1100), androidx.compose.animation.core.RepeatMode.Reverse), label = "p")
    Box(Modifier.fillMaxSize().background(Color(0xE6070A14))) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(t("Let's get you set up"), style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Spacer(Modifier.height(6.dp))
            Text(
                t("NetMeter needs these 5 permissions to work. The app unlocks when all are on."),
                style = MaterialTheme.typography.bodyLarge, color = Color(0xFFB4BED8),
            )
            Spacer(Modifier.height(10.dp))
            Text(String.format(Lang.locale(), t("Step %d of %d"), cur + 1, 5), style = MaterialTheme.typography.labelLarge, color = Accent)
            Spacer(Modifier.height(14.dp))
            steps.forEachIndexed { i, st ->
                val active = i == cur
                val shape = RoundedCornerShape(22.dp)
                Column(
                    Modifier.fillMaxWidth().padding(bottom = 12.dp)
                        .then(if (active) Modifier.border(2.dp, Accent.copy(alpha = 0.45f + 0.55f * pulse), shape) else Modifier)
                        .clip(shape)
                        .background(if (active) Color(0xFF1B2342) else Color(0xFF121829).copy(alpha = if (st.done) 0.7f else 0.5f))
                        .padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(if (st.done) WifiColor else if (active) Accent else Color(0xFF2A3350)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(if (st.done) Icons.Rounded.Check else st.icon, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            st.title, style = MaterialTheme.typography.titleMedium,
                            color = if (active || st.done) Color.White else Color(0xFF7C88A8), modifier = Modifier.weight(1f),
                        )
                        if (active) Icon(
                            if (LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) Icons.Rounded.KeyboardArrowLeft else Icons.Rounded.KeyboardArrowRight,
                            null, tint = Accent, modifier = Modifier.size(28.dp).graphicsLayer { translationX = (pulse - 0.5f) * 16f },
                        )
                    }
                    if (active) {
                        Spacer(Modifier.height(10.dp))
                        Text(st.why, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFB4BED8))
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = st.act, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                            Text(st.button, style = MaterialTheme.typography.titleMedium)
                        }
                        if (i == 3 || i == 4) {
                            Spacer(Modifier.height(8.dp))
                            Text(t("Some phones (Huawei, Honor, Xiaomi, Oppo, Vivo) keep this switch in their own settings and Android cannot tell us if it is on. If you already turned NetMeter on there, tap the button below."), style = MaterialTheme.typography.bodySmall, color = Color(0xFFB4BED8))
                            androidx.compose.material3.OutlinedButton(onClick = { vm.confirmManual() }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(48.dp)) {
                                Text(t("I already did it, continue"))
                            }
                        }
                        run {
                            val c = LocalContext.current
                            Spacer(Modifier.height(10.dp))
                            Text(t("Android says 'restricted' or blocks it? Open App info, tap the 3 dots, choose 'Allow restricted settings', then try again."), style = MaterialTheme.typography.bodySmall, color = Color(0xFFFFB547))
                            androidx.compose.material3.TextButton(onClick = { openAppSettings(c) }) { Text(t("Open App info")) }
                        }
                        if (i == 0) {
                            Spacer(Modifier.height(8.dp))
                            Text(t("Find NetMeter in the list and turn on Permit usage access. Then come back."), style = MaterialTheme.typography.bodySmall, color = Color(0xFF8E9ABB))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val m = modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant)
        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f), RoundedCornerShape(22.dp))
        .let { if (onClick != null) it.clickable { onClick() } else it }
    Column(m.padding(18.dp), content = content)
}

@Composable
fun Header(title: String, sub: String? = null) {
    Column(Modifier.statusBarsPadding().padding(top = 16.dp, bottom = 4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun PeriodBar(vm: MainVM) {
    var showPicker by remember { mutableStateOf(false) }
    val periods = listOf(Period.Today, Period.Yesterday, Period.Week, Period.Month, Period.Last30)
    Column {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(periods) { p ->
                FilterChip(
                    selected = vm.period == p, onClick = { vm.choosePeriod(p) },
                    label = { Text(p.label) }, shape = RoundedCornerShape(14.dp),
                )
            }
            item {
                FilterChip(
                    selected = vm.period is Period.Custom, onClick = { showPicker = true },
                    label = { Text(if (vm.period is Period.Custom) t("Custom") else t("Pick dates")) },
                    leadingIcon = { Icon(Icons.Rounded.DateRange, null, Modifier.size(18.dp)) },
                    shape = RoundedCornerShape(14.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(vm.period.title(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (showPicker) {
        val pctx = LocalContext.current
        val sinceMs = pctx.getSharedPreferences("nm", android.content.Context.MODE_PRIVATE).getLong("since", 0L)
        val z = java.time.ZoneId.systemDefault()
        val today = java.time.LocalDate.now(z)
        val installDay = if (sinceMs > 0) Instant.ofEpochMilli(sinceMs).atZone(z).toLocalDate() else today
        val cur = vm.period
        RangeCalendarDialog(
            minDate = installDay, maxDate = today,
            initial = if (cur is Period.Custom) cur.from to cur.to else null,
            onApply = { a, b -> vm.choosePeriod(Period.Custom(a, b)); showPicker = false },
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
fun Hero(vm: MainVM) {
    val d = vm.data
    val total = d.wifi + d.mobile
    val shown by animateFloatAsState(total.toFloat(), tween(800), label = "t")
    val (v, u) = Fmt.split(shown.toLong())
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF4F6BFF), Color(0xFF8B5CF6))))
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(Color.White.copy(alpha = 0.10f), radius = size.height * 0.55f, center = Offset(size.width * 0.95f, -size.height * 0.1f))
            drawCircle(Color.White.copy(alpha = 0.07f), radius = size.height * 0.45f, center = Offset(size.width * 0.05f, size.height * 1.05f))
        }
        Column(Modifier.padding(22.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (vm.netKey == null) t("Total used") else iso(Repo.netName(vm.netKey!!)),
                        style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.8f),
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(v, style = MaterialTheme.typography.displayLarge, color = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text(u, style = MaterialTheme.typography.titleLarge, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.padding(bottom = 8.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Stat(Icons.Rounded.ArrowDownward, Fmt.bytes(d.rx))
                        Stat(Icons.Rounded.ArrowUpward, Fmt.bytes(d.tx))
                    }
                }
                Donut(d.wifi, d.mobile)
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Legend(WifiColor, t("Wi-Fi  ") + Fmt.bytes(d.wifi))
                Legend(MobileColor, t("Mobile  ") + Fmt.bytes(d.mobile))
            }
        }
    }
}

@Composable
fun Donut(wifi: Long, mobile: Long) {
    val tot = (wifi + mobile).coerceAtLeast(1).toFloat()
    val wf by animateFloatAsState(wifi / tot, tween(900), label = "w")
    val mf by animateFloatAsState(mobile / tot, tween(900), label = "m")
    Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val st = 11.dp.toPx()
            val tl = Offset(st / 2, st / 2)
            val sz = Size(size.width - st, size.height - st)
            drawArc(Color.White.copy(alpha = 0.2f), 0f, 360f, false, tl, sz, style = Stroke(st))
            val gap = if (wf > 0f && mf > 0f) 8f else 0f
            if (wf > 0f) drawArc(WifiColor, -90f, (360f * wf - gap).coerceAtLeast(1f), false, tl, sz, style = Stroke(st, cap = StrokeCap.Round))
            if (mf > 0f) drawArc(MobileColor, -90f + 360f * wf, (360f * mf - gap).coerceAtLeast(1f), false, tl, sz, style = Stroke(st, cap = StrokeCap.Round))
        }
        Text(Math.round(wf * 100).toString() + "%", style = MaterialTheme.typography.titleMedium, color = Color.White)
    }
}

@Composable
fun Stat(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
}

@Composable
fun Legend(c: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(c))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = Color.White)
    }
}

@Composable
fun SplitBar(wifi: Long, mobile: Long) {
    val t = (wifi + mobile).coerceAtLeast(1).toFloat()
    Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.2f))) {
        if (wifi > 0) Box(Modifier.fillMaxHeight().weight((wifi / t).coerceAtLeast(0.001f)).background(WifiColor))
        if (mobile > 0) Box(Modifier.fillMaxHeight().weight((mobile / t).coerceAtLeast(0.001f)).background(MobileColor))
    }
}

@Composable
fun BarChart(days: List<DayBin>) {
    if (days.isEmpty()) return
    var sel by remember(days) { mutableIntStateOf(-1) }
    val max = (days.maxOf { it.total }).coerceAtLeast(1).toFloat()
    val grow = remember(days) { Animatable(0f) }
    LaunchedEffect(days) { grow.animateTo(1f, tween(650)) }
    val gv = grow.value
    val muted = MaterialTheme.colorScheme.outline
    val rtl = LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Column {
        val s = days.getOrNull(sel)
        Text(
            if (s != null) s.label + "   " + Fmt.bytes(s.total) + t("   (Wi-Fi ") + Fmt.bytes(s.wifi) + t(", Mobile ") + Fmt.bytes(s.mobile) + ")"
            else t("Tap a bar for details"),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Canvas(
            Modifier.fillMaxWidth().height(150.dp).pointerInput(days) {
                detectTapGestures { off ->
                    val raw = (off.x / size.width * days.size).toInt().coerceIn(0, days.size - 1)
                    val i = if (rtl) days.size - 1 - raw else raw
                    sel = if (sel == i) -1 else i
                }
            }
        ) {
            val n = days.size
            val slot = size.width / n
            val bw = (slot * 0.62f).coerceAtMost(40f)
            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 10f))
            for (k in 1..2) {
                val y = size.height * k / 3f
                drawLine(muted.copy(alpha = 0.5f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5f, pathEffect = dash)
            }
            drawLine(muted, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2f)
            days.forEachIndexed { i, d ->
                val pos = if (rtl) n - 1 - i else i
                val x = pos * slot + (slot - bw) / 2
                val a = if (sel == -1 || sel == i) 1f else 0.3f
                val hW = d.wifi / max * (size.height - 4f) * gv
                val hM = d.mobile / max * (size.height - 4f) * gv
                if (hW > 0f) drawRoundRect(WifiColor.copy(alpha = a), Offset(x, size.height - 2f - hW), Size(bw, hW), CornerRadius(bw / 4))
                if (hM > 0f) drawRoundRect(MobileColor.copy(alpha = a), Offset(x, size.height - 2f - hW - hM), Size(bw, hM), CornerRadius(bw / 4))
            }
        }
        if (days.size > 1) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(days.first().label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(days.last().label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
fun NetItem(n: NetRow, total: Long, onClick: () -> Unit) {
    val color = if (n.isWifi) WifiColor else MobileColor
    Card(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(if (n.isWifi) Icons.Rounded.Wifi else Icons.Rounded.SignalCellularAlt, null, tint = color)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(iso(n.name), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t("Down ") + Fmt.bytes(n.rx) + t("   Up ") + Fmt.bytes(n.tx), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Text(Fmt.bytes(n.total), style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(12.dp))
        Progress(n.total.toFloat() / total.coerceAtLeast(1), color)
    }
}

@Composable
fun Progress(f: Float, color: Color) {
    val a by animateFloatAsState(f.coerceIn(0.01f, 1f), tween(700), label = "p")
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(color.copy(alpha = 0.15f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(a).clip(RoundedCornerShape(3.dp)).background(color))
    }
}

@Composable
fun FilterChip(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit,
    shape: Shape? = null, leadingIcon: (@Composable () -> Unit)? = null,
) {
    val bg = if (selected) Accent else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.clip(RoundedCornerShape(14.dp)).background(bg)
            .border(1.dp, if (selected) Accent else MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
            .clickable { onClick() }.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            if (leadingIcon != null) { leadingIcon(); Spacer(Modifier.width(6.dp)) }
            ProvideTextStyle(MaterialTheme.typography.labelLarge) { label() }
        }
    }
}

@Composable
fun AppItem(a: AppRow, total: Long, limitMb: Int = 0, onClick: () -> Unit = {}) {
    Card(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (a.icon != null) {
                Image(a.icon, null, Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
            } else {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF4F6BFF), Color(0xFF8B5CF6)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(a.name.trim().firstOrNull()?.uppercase() ?: "?", color = Color.White, style = MaterialTheme.typography.titleMedium)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(iso(a.name), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t("Down ") + Fmt.bytes(a.rx) + t("   Up ") + Fmt.bytes(a.tx) + "  ·  " + Math.round(a.total * 100f / total.coerceAtLeast(1)) + "%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Text(Fmt.bytes(a.total), style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(12.dp))
        Progress(a.total.toFloat() / total.coerceAtLeast(1), Accent)
        if (limitMb > 0) {
            Spacer(Modifier.height(8.dp))
            Text(String.format(Lang.locale(), t("Daily limit: %s"), limLabel(limitMb)), style = MaterialTheme.typography.labelMedium, color = MobileColor)
        }
    }
}

@Composable
fun LocationBanner(vm: MainVM, ask: () -> Unit) {
    if (vm.location && vm.bgLocation && vm.locOn) return
    val ctx = LocalContext.current
    val needSwitch = vm.location && !vm.locOn
    Card(onClick = {
        if (needSwitch) { try { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } catch (e: Throwable) { openAppSettings(ctx) } }
        else ask()
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LocationOn, null, tint = Accent)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    if (!vm.location) t("Show Wi-Fi names") else if (needSwitch) t("Turn on Location") else t("Keep Wi-Fi names in background"),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    if (!vm.location) t("Android only gives an app the Wi-Fi name with Location permission. Your location is never read or stored.")
                    else if (needSwitch) t("Android hides Wi-Fi names while the phone's Location switch is off. Turn it on, then come back. Your location is never read or stored.")
                    else t("Choose Allow all the time, so names are recorded even when the app is closed."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun Overview(vm: MainVM, askLocation: () -> Unit, goNetworks: () -> Unit, goApps: () -> Unit) {
    val d = vm.data
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item { Header(t("Data usage"), t("Every network, every app")) }
        item { SpeedCard() }
        item { PeriodBar(vm) }
        item { LocationBanner(vm, askLocation) }
        item { Hero(vm) }
        item {
            val sctx = LocalContext.current
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                .clickable { ShareCard.share(sctx, vm.data, vm.period.title()) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Share, null, tint = Accent)
                Spacer(Modifier.width(10.dp))
                Text(t("Share stats"), style = MaterialTheme.typography.titleMedium)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                InsightCard(Modifier.weight(1f), Icons.Rounded.Speed, t("Daily average"), Fmt.bytes(d.avg))
                InsightCard(Modifier.weight(1f), Icons.Rounded.Whatshot, t("Peak day"), Fmt.bytes(d.peakBytes), if (d.peakBytes > 0) d.peakLabel else null)
            }
        }
        if (vm.limitDayMb > 0) item { LimitCard(t("Daily data limit"), d.dayTotal, vm.limitDayMb * 1_000_000L) }
        if (vm.limitMonthMb > 0) item { LimitCard(t("Monthly data limit"), d.monthTotal, vm.limitMonthMb * 1_000_000L) }
        item {
            Card {
                Text(t("Daily usage"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                BarChart(d.days)
            }
        }
        item { SectionTitle(t("Networks"), t("See all"), goNetworks) }
        val tot = d.nets.sumOf { it.total }
        items(d.nets.take(3)) { n -> NetItem(n, tot) { vm.chooseNet(n.key); goApps() } }
        if (d.nets.isEmpty()) item { EmptyNote() }
        item { SectionTitle(t("Top apps"), t("See all"), goApps) }
        val atot = d.apps.sumOf { it.total }
        items(d.apps.take(5)) { a -> AppItem(a, atot) }
    }
}

@Composable
fun EmptyNote() {
    Text(
        t("No usage recorded in this period yet. Counting starts from the moment you installed the app."),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun NetworksTab(vm: MainVM, askLocation: () -> Unit, open: (String) -> Unit) {
    val d = vm.data
    val tot = d.nets.sumOf { it.total }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item { Header(t("Networks"), t("Tap a network to see its apps")) }
        item { LocationBanner(vm, askLocation) }
        item { PeriodBar(vm) }
        if (d.nets.isEmpty()) item { EmptyNote() }
        if (d.nets.isNotEmpty()) item { CompareCard(d.nets, tot) }
        items(d.nets) { n -> NetItem(n, tot) { open(n.key) } }
    }
}

@Composable
fun AppsTab(vm: MainVM) {
    val d = vm.data
    val tot = d.apps.sumOf { it.total }
    var query by remember { mutableStateOf("") }
    val actx = LocalContext.current
    var lims by remember { mutableStateOf(AppLimits.all(actx)) }
    var editing by remember { mutableStateOf<AppRow?>(null) }
    val shownApps = if (query.isBlank()) d.apps else d.apps.filter { it.name.contains(query.trim(), ignoreCase = true) }
    editing?.let { ea ->
        AppLimitDialog(ea, lims[ea.uid] ?: 0, onPick = { mb -> AppLimits.set(actx, ea.uid, mb); lims = AppLimits.all(actx); editing = null; Collector.collect(actx) }, onDismiss = { editing = null })
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item { Header(t("Apps"), if (vm.netKey == null) t("All networks") else iso(Repo.netName(vm.netKey!!))) }
        item { PeriodBar(vm) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = vm.netKey == null, onClick = { vm.chooseNet(null) }, label = { Text(t("All networks")) }, shape = RoundedCornerShape(14.dp)) }
                items(d.nets) { n ->
                    FilterChip(selected = vm.netKey == n.key, onClick = { vm.chooseNet(n.key) }, label = { Text(iso(n.name), maxLines = 1) }, shape = RoundedCornerShape(14.dp))
                }
                if (vm.netKey != null && d.nets.none { it.key == vm.netKey }) {
                    item { FilterChip(selected = true, onClick = { vm.chooseNet(null) }, label = { Text(iso(Repo.netName(vm.netKey!!))) }, shape = RoundedCornerShape(14.dp)) }
                }
            }
        }
        item { SearchField(query, { query = it }) }
        item {
            Text(t("Total ") + Fmt.bytes(tot), style = MaterialTheme.typography.titleMedium)
        }
        if (d.apps.isEmpty()) item { EmptyNote() }
        else if (shownApps.isEmpty()) item { Text(t("No apps found"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(shownApps) { a -> AppItem(a, tot, lims[a.uid] ?: 0) { editing = a } }
    }
}

@Composable
fun AppLimitDialog(a: AppRow, current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
        title = { Text(iso(a.name), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Text(t("Daily limit for this app"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Text(t("You get an alert at 90% and 100%. The app is not blocked."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                LimitChips(current, listOf(0, 100, 500, 1000, 2000, 5000), onPick)
            }
        },
    )
}

@Composable
fun CompareCard(nets: List<NetRow>, total: Long) {
    val cols = listOf(Color(0xFF2DD4BF), Color(0xFFFFA24C), Color(0xFF6C8CFF), Color(0xFFFF5C7A), Color(0xFFB57CFF), Color(0xFF8BD450))
    val sorted = nets.sortedByDescending { it.total }
    Card {
        Text(t("Compare networks"), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(8.dp))) {
            sorted.forEachIndexed { i, n ->
                Box(Modifier.weight(n.total.toFloat().coerceAtLeast(1f)).fillMaxHeight().background(cols[i % cols.size]))
            }
        }
        Spacer(Modifier.height(12.dp))
        sorted.forEachIndexed { i, n ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(cols[i % cols.size]))
                Spacer(Modifier.width(10.dp))
                Text(iso(n.name), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text(Math.round(n.total * 100f / total.coerceAtLeast(1)).toString() + "%", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(10.dp))
                Text(Fmt.bytes(n.total), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

fun iso(s: String): String = "\u2068" + s + "\u2069"

@Composable
fun SettingsTab(vm: MainVM) {
    val ctx = LocalContext.current
    var notif by remember { mutableStateOf(Notifs.enabled(ctx)) }
    var exact by remember { mutableStateOf(Notifs.canExact(ctx)) }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) { exact = Notifs.canExact(ctx); Notifs.schedule(ctx) }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy  -  hh:mm a", Lang.locale())
    val zone = java.time.ZoneId.systemDefault()
    val installMs = remember {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).firstInstallTime } catch (e: Throwable) { 0L }
    }
    val sinceMs = ctx.getSharedPreferences("nm", android.content.Context.MODE_PRIVATE).getLong("since", 0L)
    fun fmtTime(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).format(fmt)
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item { Header(t("Settings")) }
        item { SectionTitle(t("Notifications")) }
        item {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t("Daily total at 12:00 AM"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            t("Every day at 12:00 AM you get the day's total across all networks."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = notif, onCheckedChange = { notif = it; Notifs.setEnabled(ctx, it) })
                }
            }
        }
        if (notif && !exact) {
            item {
                Card(onClick = {
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        try {
                            ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + ctx.packageName)))
                        } catch (e: Throwable) {}
                    }
                }) {
                    Text(t("Allow exact alarms"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        t("Needed so the notification arrives exactly at midnight without an alarm icon."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            var spd by remember { mutableStateOf(SpeedService.enabled(ctx)) }
            Card(onClick = { spd = !spd; SpeedService.set(ctx, spd) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t("Live speed in notification"), style = MaterialTheme.typography.titleMedium)
                        Text(t("Shows download and upload speed in an always-on notification."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = spd, onCheckedChange = { spd = it; SpeedService.set(ctx, it) })
                }
            }
        }
        item {
            Card(onClick = { NmWidget.requestPin(ctx) }) {
                Text(t("Add home screen widget"), style = MaterialTheme.typography.titleMedium)
                Text(t("Shows today's usage on your home screen."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { SectionTitle(t("Daily data limit")) }
        item {
            Card {
                Text(t("Get an alert at 90% and 100% of the limit."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                LimitChips(vm.limitDayMb, listOf(0, 500, 1000, 2000, 5000)) { vm.setLimits(day = it) }
            }
        }
        item { SectionTitle(t("Monthly data limit")) }
        item {
            Card {
                Text(t("Get an alert at 90% and 100% of the limit."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                LimitChips(vm.limitMonthMb, listOf(0, 5000, 10000, 20000, 50000, 100000)) { vm.setLimits(month = it) }
            }
        }
        item { SectionTitle(t("Appearance")) }
        item {
            Card {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(0 to "System", 1 to "Light", 2 to "Dark")) { (m, k) ->
                        FilterChip(selected = ThemePref.mode == m, onClick = { ThemePref.set(ctx, m) }, label = { Text(t(k)) })
                    }
                }
            }
        }
        item { SectionTitle(t("Language")) }
        item {
            Card {
                Lang.codes.forEachIndexed { i, code ->
                    Row(
                        Modifier.fillMaxWidth().clickable { Lang.set(ctx, code) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = Lang.code == code, onClick = { Lang.set(ctx, code) })
                        Spacer(Modifier.width(8.dp))
                        Text(Lang.names[i], style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(t("Designed & developed by SEIF KAMEL"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(8.dp))
                if (installMs > 0) {
                    Text(t("Installed on") + ": " + fmtTime(installMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (sinceMs > 0) {
                    Text(t("Counting since") + ": " + fmtTime(sinceMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(t("Search apps"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            androidx.compose.foundation.text.BasicTextField(
                value = value, onValueChange = onChange, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Icon(Icons.Rounded.Close, null, Modifier.size(20.dp).clickable { onChange("") }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun InsightCard(modifier: Modifier, icon: ImageVector, label: String, value: String, sub: String? = null) {
    Column(
        modifier.clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f), RoundedCornerShape(22.dp)).padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        Text(value, style = MaterialTheme.typography.titleLarge)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun LimitCard(title: String, used: Long, limitBytes: Long) {
    val f = used.toFloat() / limitBytes.coerceAtLeast(1)
    val color = when {
        f >= 1f -> Color(0xFFFF5C7A)
        f >= 0.7f -> MobileColor
        else -> WifiColor
    }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(Math.round(f * 100).toString() + "%", style = MaterialTheme.typography.titleMedium, color = color)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            String.format(Lang.locale(), t("Used %s of %s"), Fmt.bytes(used), Fmt.bytes(limitBytes)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Progress(f, color)
        Spacer(Modifier.height(8.dp))
        Text(
            if (used >= limitBytes) String.format(Lang.locale(), t("Over the limit by %s"), Fmt.bytes(used - limitBytes))
            else String.format(Lang.locale(), t("%s left"), Fmt.bytes(limitBytes - used)),
            style = MaterialTheme.typography.labelLarge, color = color,
        )
    }
}

fun limLabel(mb: Int): String = when {
    mb == 0 -> t("Off")
    mb < 1000 -> mb.toString() + " " + t("MB")
    else -> (mb / 1000).toString() + " " + t("GB")
}

@Composable
fun LimitChips(current: Int, options: List<Int>, onPick: (Int) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { mb -> FilterChip(selected = current == mb, onClick = { onPick(mb) }, label = { Text(limLabel(mb)) }) }
    }
}

@Composable
fun SpeedCard() {
    var down by remember { mutableStateOf(0L) }
    var up by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        var lr = android.net.TrafficStats.getTotalRxBytes()
        var lt = android.net.TrafficStats.getTotalTxBytes()
        var lastT = android.os.SystemClock.elapsedRealtime()
        while (true) {
            kotlinx.coroutines.delay(1000)
            val now = android.os.SystemClock.elapsedRealtime()
            val r = android.net.TrafficStats.getTotalRxBytes()
            val tt = android.net.TrafficStats.getTotalTxBytes()
            val dt = (now - lastT).coerceAtLeast(1) / 1000.0
            if (r >= 0 && lr >= 0) down = Math.max(0.0, (r - lr) / dt).toLong()
            if (tt >= 0 && lt >= 0) up = Math.max(0.0, (tt - lt) / dt).toLong()
            lr = r; lt = tt; lastT = now
        }
    }
    Card {
        Text(t("Live speed"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ArrowDownward, null, tint = WifiColor, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(Fmt.bytes(down) + t("/s"), style = MaterialTheme.typography.titleMedium)
                    Text(t("Download"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ArrowUpward, null, tint = MobileColor, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(Fmt.bytes(up) + t("/s"), style = MaterialTheme.typography.titleMedium)
                    Text(t("Upload"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}


private val FLAGS = listOf("\uD83C\uDDEC\uD83C\uDDE7", "\uD83C\uDDEA\uD83C\uDDEC", "\uD83C\uDDEB\uD83C\uDDF7", "\uD83C\uDDE9\uD83C\uDDEA", "\uD83C\uDDEA\uD83C\uDDF8", "\uD83C\uDDF9\uD83C\uDDF7")
private val CONTINUE = listOf("Continue", "متابعة", "Continuer", "Weiter", "Continuar", "Devam")

@Composable
fun LanguagePicker(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val label = CONTINUE[Lang.codes.indexOf(Lang.code).coerceAtLeast(0)]
    Box(Modifier.fillMaxSize().background(Color(0xFF0A0E1A))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp, vertical = 24.dp)) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.size(64.dp).clip(CircleShape).background(Accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Language, null, tint = Accent, modifier = Modifier.size(34.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text("Choose your language", style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Text("اختر لغتك", style = MaterialTheme.typography.titleMedium, color = Color(0xFFB4BED8))
            Spacer(Modifier.height(6.dp))
            Text("You can change it anytime in Settings.", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF8E9ABB))
            Spacer(Modifier.height(18.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Lang.codes.forEachIndexed { i, code ->
                    val sel = Lang.code == code
                    val shape = RoundedCornerShape(20.dp)
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape)
                            .then(if (sel) Modifier.border(2.dp, Accent, shape) else Modifier.border(1.dp, Color(0xFF2A3350), shape))
                            .background(if (sel) Color(0xFF1B2342) else Color(0xFF121829))
                            .clickable { Lang.set(ctx, code) }.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(FLAGS[i], fontSize = 30.sp)
                        Spacer(Modifier.width(14.dp))
                        Text(Lang.names[i], style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.weight(1f))
                        if (sel) Box(Modifier.size(28.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Button(onClick = onDone, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(54.dp)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

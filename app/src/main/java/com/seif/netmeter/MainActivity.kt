package com.seif.netmeter

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainVM(app: Application) : AndroidViewModel(app) {
    var tab by mutableStateOf(0)
    var limitDayMb by mutableStateOf(Notifs.limitDayMb(app))
    var limitMonthMb by mutableStateOf(Notifs.limitMonthMb(app))
    fun setLimits(day: Int? = null, month: Int? = null) {
        val e = getApplication<Application>().getSharedPreferences("nm", android.content.Context.MODE_PRIVATE).edit()
        if (day != null) { limitDayMb = day; e.putInt("limit_day", day).remove("lim_d_state") }
        if (month != null) { limitMonthMb = month; e.putInt("limit_month", month).remove("lim_m_state") }
        e.apply()
        reload(true)
    }
    var period by mutableStateOf<Period>(Period.Today)
    var netKey by mutableStateOf<String?>(null)
    var data by mutableStateOf(UiData())
    var loading by mutableStateOf(true)
    var usageAccess by mutableStateOf(Perm.hasUsageAccess(app))
    var location by mutableStateOf(Perm.hasLocation(app))
    var bgLocation by mutableStateOf(Perm.hasBgLocation(app))
    var locOn by mutableStateOf(Perm.locationOn(app))
    var notif by mutableStateOf(Perm.hasNotif(app))
    var bgOk by mutableStateOf(BgHealth.stepDone(app))
    var bgProblem by mutableStateOf<String?>(null)
    var battery by mutableStateOf(Perm.batteryOk(app))
    val allGranted get() = usageAccess && location && notif && battery && bgOk

    fun confirmManual() { BgHealth.confirmManual(getApplication<Application>()); refreshPerms() }

    fun refreshPerms() {
        val a = getApplication<Application>()
        usageAccess = Perm.hasUsageAccess(a)
        location = Perm.hasLocation(a)
        bgLocation = Perm.hasBgLocation(a)
        locOn = Perm.locationOn(a)
        notif = Perm.hasNotif(a)
        battery = Perm.batteryOk(a)
        bgOk = BgHealth.stepDone(a)
        bgProblem = try { BgHealth.problem(a) } catch (e: Throwable) { null }
    }

    fun reload(collect: Boolean) {
        val a = getApplication<Application>()
        viewModelScope.launch {
            val d = withContext(Dispatchers.IO) {
                if (collect && Perm.hasUsageAccess(a)) Collector.collect(a)
                val (f, t) = period.range()
                Repo.load(a, f, t, netKey)
            }
            data = d
            loading = false
        }
    }

    fun choosePeriod(p: Period) { period = p; reload(false) }
    fun chooseNet(k: String?) { netKey = k; reload(false) }
}

class MainActivity : ComponentActivity() {
    private val vm: MainVM by viewModels()

    private fun handle(i: Intent?) {
        val tabX = i?.getIntExtra("tab", -1) ?: -1
        if (tabX in 0..4) { vm.tab = tabX; i?.removeExtra("tab") }
        i?.data?.let { u ->
            if (u.scheme == "netmeter") { GInvite.decode(u.toString())?.let { GroupUi.confirm = it; vm.tab = 3 } }
        }
        val day = i?.getLongExtra("open_day", -1L) ?: -1L
        if (day > 0) {
            val d = java.time.Instant.ofEpochMilli(day).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            vm.tab = 0
            vm.netKey = null
            vm.period = Period.Custom(d, d)
            vm.reload(true)
            i?.removeExtra("open_day")
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.load(this)
        ThemePref.load(this)
        handle(intent)
        enableEdgeToEdge()
        setContent { CompositionLocalProvider(LocalLayoutDirection provides if (Lang.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) { NetMeterTheme { Root() } } }
    }
}

@Composable
fun Root() {
    val vm: MainVM = viewModel()
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(false) }
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) { resumed = true; vm.refreshPerms(); vm.reload(true) }
            if (e == Lifecycle.Event.ON_PAUSE) resumed = false
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(Lang.code) { vm.reload(false) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        vm.refreshPerms()
        if (!ok && !Perm.hasNotif(ctx)) openAppSettings(ctx)
    }
    val fineLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        vm.refreshPerms()
        if (!ok && !Perm.hasLocation(ctx)) openAppSettings(ctx)
    }
    LaunchedEffect(resumed) {
        while (resumed) { delay(15_000); vm.reload(true) }
    }

    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refreshPerms()
    }
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refreshPerms() }

    var showSplash by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    Box(Modifier.fillMaxSize()) {
    MainScreen(
        vm,
        openUsageSettings = {
            val i = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + ctx.packageName))
            try { ctx.startActivity(i) } catch (e: Throwable) { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        },
        askBattery = {
            try { ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))) }
            catch (e: Throwable) { try { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (e2: Throwable) { openAppSettings(ctx) } }
        },
        askBg = { BgHealth.openSettings(ctx, null); vm.refreshPerms() },
        askNotif = { if (android.os.Build.VERSION.SDK_INT >= 33) notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) },
        askFine = { fineLauncher.launch(android.Manifest.permission.ACCESS_FINE_LOCATION) },
        askLocation = {
            if (!Perm.hasLocation(ctx)) locLauncher.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION))
            else bgLauncher.launch(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        },
    )
    var langChosen by remember { mutableStateOf(ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).getBoolean("lang_chosen", false)) }
    if (!langChosen) LanguagePicker {
        ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).edit().putBoolean("lang_chosen", true).apply()
        langChosen = true
    }
    var nameSet by remember { mutableStateOf(GroupUi.deviceName(ctx).isNotEmpty()) }
    if (langChosen && !nameSet) NameScreen { nameSet = true; GroupBus.bump() }
    LaunchedEffect(resumed) { while (resumed) { vm.refreshPerms(); delay(20_000) } }
    val bp = vm.bgProblem
    if (langChosen && nameSet && bp != null && vm.allGranted) BackgroundBlock(bp) { vm.refreshPerms() }
    if (showSplash) Splash { showSplash = false }
    }
}

fun openAppSettings(ctx: android.content.Context) {
    try {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Throwable) {}
}

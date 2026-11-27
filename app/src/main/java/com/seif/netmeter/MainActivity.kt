package com.seif.netmeter

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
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
    var period by mutableStateOf<Period>(Period.Today)
    var netKey by mutableStateOf<String?>(null)
    var data by mutableStateOf(UiData())
    var loading by mutableStateOf(true)
    var usageAccess by mutableStateOf(Perm.hasUsageAccess(app))
    var location by mutableStateOf(Perm.hasLocation(app))
    var bgLocation by mutableStateOf(Perm.hasBgLocation(app))

    fun refreshPerms() {
        val a = getApplication<Application>()
        usageAccess = Perm.hasUsageAccess(a)
        location = Perm.hasLocation(a)
        bgLocation = Perm.hasBgLocation(a)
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { NetMeterTheme { Root() } } }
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
    LaunchedEffect(resumed) {
        while (resumed) { delay(15_000); vm.reload(true) }
    }

    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refreshPerms()
    }
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refreshPerms() }

    MainScreen(
        vm,
        openUsageSettings = {
            val i = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + ctx.packageName))
            try { ctx.startActivity(i) } catch (e: Throwable) { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        },
        askLocation = {
            if (!Perm.hasLocation(ctx)) locLauncher.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION))
            else bgLauncher.launch(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        },
    )
}

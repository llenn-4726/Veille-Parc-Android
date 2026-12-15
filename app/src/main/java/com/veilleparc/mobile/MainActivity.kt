package com.veilleparc.mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    /** A veilleparc://pair link this activity was opened with, waiting for the user to confirm it. */
    private val incomingLink = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After a rotation the link was already shown: do not ask again.
        if (savedInstanceState == null) incomingLink.value = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString
        setContent { VeilleParcTheme { App(incomingLink.value, onLinkTaken = { incomingLink.value = null }) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) incomingLink.value = intent.dataString
    }
}

private enum class Tab { Fleet, Phone, Settings }

@Composable
private fun App(incomingLink: String?, onLinkTaken: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }
    var settings by remember { mutableStateOf(store.load()) }
    var tab by rememberSaveable { mutableStateOf(if (store.load().hasServer) Tab.Fleet else Tab.Settings) }
    // Pairing link from the QR code, the clipboard or another app, shown for confirmation.
    var link by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(incomingLink) { if (incomingLink != null) { link = incomingLink; onLinkTaken() } }

    link?.let { text ->
        LinkDialog(text, settings, onDismiss = { link = null }, onConnect = { parsed ->
            val updated = parsed.applyTo(settings)
            store.save(updated)
            settings = updated
            link = null
            tab = Tab.Fleet
            if (store.sendEnabled && updated.canSend) ReportService.start(context)
        })
    }

    Scaffold(
        containerColor = Palette.background,
        bottomBar = {
            NavigationBar(containerColor = Palette.surface, tonalElevation = 0.dp) {
                val colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Palette.accentStrong, selectedTextColor = Palette.accentStrong,
                    indicatorColor = Palette.accentSoft, unselectedIconColor = Palette.muted, unselectedTextColor = Palette.muted,
                )
                NavigationBarItem(tab == Tab.Fleet, { tab = Tab.Fleet }, { Icon(Icons.Outlined.Home, null) }, label = { Text(stringResource(R.string.tab_fleet)) }, colors = colors)
                NavigationBarItem(tab == Tab.Phone, { tab = Tab.Phone }, { Icon(Icons.Outlined.Phone, null) }, label = { Text(stringResource(R.string.tab_phone)) }, colors = colors)
                NavigationBarItem(tab == Tab.Settings, { tab = Tab.Settings }, { Icon(Icons.Outlined.Settings, null) }, label = { Text(stringResource(R.string.tab_settings)) }, colors = colors)
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                Tab.Fleet -> FleetScreen(settings, openSettings = { tab = Tab.Settings }, onTrust = { fingerprint ->
                    val updated = settings.copy(pin = fingerprint)
                    store.save(updated)
                    settings = updated
                })
                Tab.Phone -> PhoneScreen(store, settings, openSettings = { tab = Tab.Settings })
                Tab.Settings -> SettingsScreen(settings, onLink = { link = it }, onSave = { updated ->
                    store.save(updated)
                    settings = updated
                    if (store.sendEnabled && updated.canSend) ReportService.start(context)
                })
            }
        }
    }
}

// ---------- Pairing link ----------

/**
 * Asks before using a pairing link: it replaces the console address and the code, and any app
 * or web page can open a veilleparc:// link.
 */
@Composable
private fun LinkDialog(text: String, settings: ServerSettings, onDismiss: () -> Unit, onConnect: (PairingLink) -> Unit) {
    val parsed = remember(text) { parsePairingLink(text) }
    if (parsed == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.link_invalid)) },
            text = { Text(stringResource(R.string.link_invalid_text)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.link_ok)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.link_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.link_text, parsed.displayAddress), fontSize = 14.sp, color = Palette.text)
                if (parsed.name.isNotBlank()) Text(stringResource(R.string.link_name, parsed.name), fontSize = 13.sp, color = Palette.textSoft)
                if (parsed.secure) {
                    Text(stringResource(R.string.link_secure), fontSize = 13.sp, color = Palette.textSoft)
                    Fingerprint(parsed.fingerprint)
                } else {
                    Text(stringResource(R.string.link_plain), fontSize = 13.sp, color = Palette.warn)
                }
                if (settings.hasServer && !settings.host.equals(parsed.host, ignoreCase = true)) {
                    Text(stringResource(R.string.link_replaces, settings.displayAddress), fontSize = 13.sp, color = Palette.warn)
                }
            }
        },
        confirmButton = { Button(onClick = { onConnect(parsed) }) { Text(stringResource(R.string.link_connect)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.link_cancel)) } },
    )
}

// ---------- Header ----------

@Composable
private fun Header(title: String, subtitle: String?, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(34.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Palette.text)
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = Palette.muted)
        }
        action?.invoke()
    }
}

// ---------- Fleet ----------

private sealed interface FleetState {
    data object Loading : FleetState
    data class Loaded(val overview: Overview, val receivedAt: Long) : FleetState
    data class Failed(val error: ApiError, val previous: Overview?) : FleetState
}

@Composable
private fun FleetScreen(settings: ServerSettings, openSettings: () -> Unit, onTrust: (String) -> Unit) {
    var state by remember(settings) { mutableStateOf<FleetState>(FleetState.Loading) }
    var refreshKey by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Refreshes every 10 seconds while the screen is visible.
    LaunchedEffect(settings, refreshKey) {
        if (!settings.canView) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                state = try {
                    FleetState.Loaded(withContext(Dispatchers.IO) { Api.fetchOverview(settings) }, System.currentTimeMillis())
                } catch (error: ApiError) {
                    FleetState.Failed(error, (state as? FleetState.Loaded)?.overview ?: (state as? FleetState.Failed)?.previous)
                }
                delay(10_000)
            }
        }
    }

    val overview = when (val current = state) { is FleetState.Loaded -> current.overview; is FleetState.Failed -> current.previous; else -> null }
    val alerts = overview?.let { alertsOf(it) }.orEmpty()
    val updated = (state as? FleetState.Loaded)?.receivedAt?.let { stringResource(R.string.fleet_updated, DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(it))) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Header(stringResource(R.string.fleet_title), updated ?: settings.displayAddress.ifEmpty { null }) {
                if (settings.canView) IconButton(onClick = { state = FleetState.Loading; refreshKey++ }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.refresh), tint = Palette.textSoft) }
            }
        }
        if (!settings.canView) {
            item { Box(Modifier.padding(horizontal = 16.dp)) { SetupCard(openSettings) } }
            return@LazyColumn
        }
        val failure = state as? FleetState.Failed
        val newCertificate = failure?.error as? ApiError.NewCertificate
        if (newCertificate != null) item { Box(Modifier.padding(horizontal = 16.dp)) { TrustCard(newCertificate.fingerprint, settings.displayAddress) { onTrust(newCertificate.fingerprint) } } }
        else if (failure != null) item { Box(Modifier.padding(horizontal = 16.dp)) { ErrorCard(failure.error, forView = true, openSettings = openSettings) } }
        if (state is FleetState.Loading) item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.accent) } }
        if (overview != null) {
            item { Box(Modifier.padding(horizontal = 16.dp)) { Summary(overview, alerts.size) } }
            if (alerts.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.fleet_alerts), Modifier.padding(start = 20.dp, top = 8.dp)) }
                items(alerts) { alert -> Box(Modifier.padding(horizontal = 16.dp)) { AlertRow(alert) } }
            }
            item { SectionTitle(stringResource(R.string.fleet_devices), Modifier.padding(start = 20.dp, top = 8.dp)) }
            items(overview.devices, key = { it.id }) { device -> Box(Modifier.padding(horizontal = 16.dp)) { DeviceCard(device, overview.generatedAt) } }
        }
    }
}

@Composable
private fun SetupCard(openSettings: () -> Unit) {
    Panel {
        SectionTitle(stringResource(R.string.setup_title))
        Text(stringResource(R.string.setup_text), fontSize = 13.sp, color = Palette.textSoft)
        Button(onClick = openSettings) { Text(stringResource(R.string.setup_button)) }
    }
}

/** First HTTPS connection: shows the console's fingerprint so the user can compare it before trusting it. */
@Composable
private fun TrustCard(fingerprint: String, address: String, onTrust: () -> Unit) {
    Panel {
        SectionTitle(stringResource(R.string.trust_title))
        Text(stringResource(R.string.trust_text, address), fontSize = 13.sp, color = Palette.textSoft)
        Fingerprint(fingerprint)
        Text(stringResource(R.string.trust_warning), fontSize = 12.sp, color = Palette.warn)
        Button(onClick = onTrust) { Text(stringResource(R.string.trust_button)) }
    }
}

@Composable
private fun Fingerprint(fingerprint: String) {
    Text(
        Pinning.display(fingerprint), fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp, color = Palette.text,
        modifier = Modifier.fillMaxWidth().background(Palette.surfaceMuted, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
    )
}

@Composable
private fun ErrorCard(error: ApiError, forView: Boolean, openSettings: (() -> Unit)?) {
    val (title, hint) = errorText(error, forView)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ResultBox(ok = false, title = title, hint = hint)
        if (error is ApiError.CertificateChanged) Fingerprint(error.fingerprint)
        if (openSettings != null && (error is ApiError.Unauthorized || error is ApiError.Expired || error is ApiError.Network || error is ApiError.CertificateChanged || error is ApiError.HttpsRequired || error is ApiError.EncryptedReportsOnly)) {
            TextButton(onClick = openSettings) { Text(stringResource(R.string.open_settings)) }
        }
    }
}

@Composable
fun errorText(error: ApiError, forView: Boolean): Pair<String, String> = when (error) {
    ApiError.Disabled -> stringResource(R.string.err_disabled) to stringResource(R.string.err_disabled_hint)
    ApiError.LanOnly -> stringResource(R.string.err_lan_only) to stringResource(R.string.err_lan_only_hint)
    ApiError.HttpsRequired -> stringResource(R.string.err_https_required) to stringResource(R.string.err_https_required_hint)
    is ApiError.NewCertificate -> stringResource(R.string.trust_title) to stringResource(R.string.err_new_cert_hint)
    is ApiError.CertificateChanged -> stringResource(R.string.err_cert_changed) to stringResource(R.string.err_cert_changed_hint)
    ApiError.Unauthorized -> if (forView) stringResource(R.string.err_view_code) to stringResource(R.string.err_view_code_hint)
        else stringResource(R.string.err_pairing_code) to stringResource(R.string.err_pairing_code_hint)
    ApiError.Expired -> stringResource(R.string.err_expired) to stringResource(R.string.err_expired_hint)
    ApiError.EncryptedReportsOnly -> stringResource(R.string.err_encrypted_only) to stringResource(R.string.err_encrypted_only_hint)
    ApiError.Timeout -> stringResource(R.string.err_timeout) to stringResource(R.string.err_timeout_hint)
    is ApiError.Network -> stringResource(R.string.err_network) to stringResource(R.string.err_network_hint)
    is ApiError.Http -> stringResource(R.string.err_http, error.code) to stringResource(R.string.err_old_console_hint)
    ApiError.BadData -> stringResource(R.string.err_bad_data) to stringResource(R.string.err_old_console_hint)
}

@Composable
private fun Summary(overview: Overview, alertCount: Int) {
    val online = overview.devices.count { it.online }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SummaryTile(stringResource(R.string.summary_devices), overview.devices.size.toString(), Palette.text, Modifier.weight(1f))
        SummaryTile(stringResource(R.string.summary_online), online.toString(), Palette.accent, Modifier.weight(1f))
        SummaryTile(stringResource(R.string.summary_alerts), alertCount.toString(), if (alertCount > 0) Palette.danger else Palette.text, Modifier.weight(1f))
    }
}

@Composable
private fun SummaryTile(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Panel(modifier) {
        SmallLabel(label)
        Text(value, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

private data class AlertItem(val name: String, val message: String)

@Composable
private fun alertsOf(overview: Overview): List<AlertItem> {
    val items = mutableListOf<AlertItem>()
    if (!overview.admin.metrics.connected) items += AlertItem(overview.admin.metrics.hostName, stringResource(R.string.alert_admin_network))
    // Devices in planned maintenance are expected to be off: the console raises no alert for them.
    overview.clients.filter { !it.online && !it.inMaintenance }.forEach {
        items += AlertItem(it.metrics.hostName, stringResource(R.string.alert_silent, age(overview.generatedAt - it.lastSeen)))
    }
    overview.incidents.forEach {
        val metric = when (it.metric) {
            "cpu" -> stringResource(R.string.metric_cpu); "ram" -> stringResource(R.string.metric_ram); "disk" -> stringResource(R.string.metric_disk)
            "receiverLatency" -> stringResource(R.string.metric_latency); "httpErrors" -> stringResource(R.string.metric_errors); else -> it.metric
        }
        items += AlertItem(it.hostName, stringResource(R.string.alert_incident, metric, number(it.value), it.unit, number(it.threshold), age(overview.generatedAt - it.startedAt)))
    }
    return items
}

@Composable
private fun AlertRow(alert: AlertItem) {
    Panel {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.padding(top = 6.dp).size(8.dp).background(Palette.disk, RoundedCornerShape(4.dp)))
            Column {
                Text(alert.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Palette.text)
                Text(alert.message, fontSize = 13.sp, color = Palette.textSoft)
            }
        }
    }
}

@Composable
private fun DeviceCard(device: Device, now: Long) {
    var expanded by rememberSaveable(device.id) { mutableStateOf(false) }
    val metrics = device.metrics
    val disk = metrics.mainDisk
    val subtitle = when {
        device.isAdmin -> stringResource(R.string.device_admin_subtitle, metrics.osName, metrics.cpuCount)
        else -> stringResource(R.string.device_remote_subtitle, metrics.osName, age(now - device.lastSeen))
    }.let { if (device.location.isNotEmpty()) "${device.location} · $it" else it }
    Panel(Modifier.clickable { expanded = !expanded }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(metrics.hostName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Palette.text, modifier = Modifier.weight(1f, fill = false), maxLines = 1)
                    if (device.isAdmin) Pill(stringResource(R.string.tag_admin), Palette.accentSoft, Palette.accentStrong)
                    if (metrics.isPhone) Pill(stringResource(R.string.tag_phone), Palette.phoneTag, Palette.phoneTagText)
                    if (device.inMaintenance) Pill(stringResource(R.string.tag_maintenance), Palette.warnSoft, Palette.warn)
                }
                Text(subtitle, fontSize = 12.sp, color = Palette.muted, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            if (device.online) Pill(stringResource(R.string.status_online), Palette.accentSoft, Palette.accentStrong, dot = true)
            else if (device.inMaintenance) Pill(stringResource(R.string.status_offline), Palette.surfaceMuted, Palette.muted, dot = true)
            else Pill(stringResource(R.string.status_offline), Palette.dangerSoft, Palette.danger, dot = true)
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (metrics.isPhone) {
                val battery = metrics.batteryPercent
                val note = if (metrics.batteryCharging == true) stringResource(R.string.charging) else null
                MetricBar(stringResource(R.string.metric_battery), battery?.let { "$it %" } ?: "—", battery?.div(100f), Palette.accent, Modifier.weight(1f), note)
            } else {
                MetricBar(stringResource(R.string.metric_cpu), "${metrics.cpuPercent} %", metrics.cpuPercent / 100f, Palette.cpu, Modifier.weight(1f))
            }
            MetricBar(stringResource(R.string.metric_ram), "${metrics.ramPercent} %", metrics.ramPercent / 100f, Palette.ram, Modifier.weight(1f))
            MetricBar(stringResource(if (metrics.isPhone) R.string.metric_storage else R.string.metric_disk), disk?.let { "${it.percent} %" } ?: "—", disk?.percent?.div(100f), Palette.disk, Modifier.weight(1f))
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HorizontalDivider(color = Palette.border)
                SmallLabel(stringResource(R.string.details_storage))
                if (metrics.disks.isEmpty()) Text(stringResource(R.string.details_none), fontSize = 13.sp, color = Palette.muted)
                metrics.disks.forEach { volume ->
                    Text("${volume.mountPoint.ifEmpty { volume.name }} · " + stringResource(R.string.details_used, bytes(volume.usedBytes), bytes(volume.totalBytes)), fontSize = 13.sp, color = Palette.textSoft)
                }
                SmallLabel(stringResource(R.string.details_network))
                if (device.sourceIp.isNotEmpty()) Text(stringResource(R.string.details_source_ip, device.sourceIp), fontSize = 13.sp, color = Palette.textSoft)
                if (metrics.interfaces.isEmpty()) Text(stringResource(R.string.details_none), fontSize = 13.sp, color = Palette.muted)
                metrics.interfaces.forEach { address ->
                    Text("${address.name} · ${address.ip} / ${address.netmask}", fontSize = 13.sp, color = Palette.textSoft, fontFamily = FontFamily.Monospace)
                }
                Text(stringResource(R.string.details_uptime, duration(metrics.uptimeSeconds)), fontSize = 12.sp, color = Palette.muted)
            }
        }
    }
}

// ---------- This phone ----------

@Composable
private fun PhoneScreen(store: SettingsStore, settings: ServerSettings, openSettings: () -> Unit) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(store.sendEnabled) }
    var status by remember { mutableStateOf(store.lastSend()) }
    var metrics by remember { mutableStateOf<Metrics?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                metrics = withContext(Dispatchers.IO) { PhoneMetrics.collect(context) }
                status = store.lastSend()
                enabled = store.sendEnabled
                delay(3_000)
            }
        }
    }

    fun setSending(on: Boolean) {
        store.sendEnabled = on
        enabled = on
        if (on) { store.clearLastSend(); status = SendStatus.Never; ReportService.start(context) } else ReportService.stop(context)
    }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { setSending(true) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Header(stringResource(R.string.phone_title), metrics?.hostName)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SectionTitle(stringResource(R.string.phone_send))
                        Text(stringResource(R.string.phone_send_text), fontSize = 13.sp, color = Palette.textSoft)
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = enabled,
                        enabled = settings.canSend || enabled,
                        onCheckedChange = { on ->
                            val needsPermission = on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            if (needsPermission) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else setSending(on)
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = Palette.accent),
                    )
                }
                when {
                    !settings.canSend -> {
                        Text(stringResource(R.string.phone_needs_pairing), fontSize = 13.sp, color = Palette.warn)
                        TextButton(onClick = openSettings, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.open_settings)) }
                    }
                    !enabled -> Text(stringResource(R.string.phone_off), fontSize = 13.sp, color = Palette.muted)
                    else -> when (val current = status) {
                        SendStatus.Never -> Text(stringResource(R.string.phone_starting), fontSize = 13.sp, color = Palette.muted)
                        is SendStatus.Ok -> ResultBox(
                            true, stringResource(R.string.phone_ok, settings.reportAddress),
                            stringResource(R.string.phone_last_sent, age(System.currentTimeMillis() / 1000 - current.at)) + " · " +
                                stringResource(if (current.encrypted) R.string.phone_encrypted else R.string.phone_not_encrypted),
                        )
                        is SendStatus.Failed -> { val (title, hint) = errorText(current.error, forView = false); ResultBox(false, title, hint = hint) }
                    }
                }
            }
            metrics?.let { current ->
                Panel {
                    SectionTitle(stringResource(R.string.phone_preview))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        val battery = current.batteryPercent
                        val note = if (current.batteryCharging == true) stringResource(R.string.charging) else null
                        MetricBar(stringResource(R.string.metric_battery), battery?.let { "$it %" } ?: "—", battery?.div(100f), Palette.accent, Modifier.weight(1f), note)
                        MetricBar(stringResource(R.string.metric_ram), "${current.ramPercent} %", current.ramPercent / 100f, Palette.ram, Modifier.weight(1f))
                        val disk = current.mainDisk
                        MetricBar(stringResource(R.string.metric_storage), disk?.let { "${it.percent} %" } ?: "—", disk?.percent?.div(100f), Palette.disk, Modifier.weight(1f))
                    }
                    current.mainDisk?.let { Text(stringResource(R.string.details_used, bytes(it.usedBytes), bytes(it.totalBytes)), fontSize = 12.sp, color = Palette.muted) }
                    Text(current.interfaces.joinToString { "${it.ip} (${it.name})" }.ifEmpty { stringResource(R.string.phone_no_wifi) }, fontSize = 12.sp, color = Palette.muted)
                    Text(stringResource(R.string.phone_cpu_note), fontSize = 12.sp, color = Palette.muted)
                }
            }
        }
    }
}

// ---------- Settings ----------

private sealed interface TestState {
    data object Idle : TestState
    data object Running : TestState
    data class Ok(val devices: Int) : TestState
    data class Failed(val error: ApiError, val candidate: ServerSettings) : TestState
}

@Composable
private fun SettingsScreen(settings: ServerSettings, onLink: (String) -> Unit, onSave: (ServerSettings) -> Unit) {
    var address by rememberSaveable { mutableStateOf(settings.displayAddress) }
    var viewerCode by rememberSaveable { mutableStateOf(settings.viewerCode) }
    var pairingCode by rememberSaveable { mutableStateOf(settings.pairingCode) }
    var showCodes by rememberSaveable { mutableStateOf(false) }
    var addressError by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var test by remember { mutableStateOf<TestState>(TestState.Idle) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val scanPrompt = stringResource(R.string.scan_prompt)
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let(onLink) }

    fun current(): ServerSettings? {
        val parsed = parseAddress(address)
        addressError = parsed == null
        return parsed?.let { address ->
            val candidate = ServerSettings(address.host, address.port, viewerCode.trim(), pairingCode.trim(), address.secure)
            // An accepted certificate only stays trusted for the same console address.
            if (candidate.sameEndpoint(settings)) candidate.copy(pin = settings.pin) else candidate
        }
    }

    fun runTest(candidate: ServerSettings) {
        test = TestState.Running
        scope.launch {
            test = try {
                TestState.Ok(withContext(Dispatchers.IO) { Api.fetchOverview(candidate) }.devices.size)
            } catch (error: ApiError) { TestState.Failed(error, candidate) }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Header(stringResource(R.string.settings_title), stringResource(R.string.settings_subtitle))
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel {
                SectionTitle(stringResource(R.string.pair_title))
                Text(stringResource(R.string.pair_text), fontSize = 13.sp, color = Palette.textSoft)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(scanPrompt).setBeepEnabled(false).setOrientationLocked(false))
                    }) { Text(stringResource(R.string.pair_scan)) }
                    OutlinedButton(onClick = { onLink(clipboard.getText()?.text.orEmpty()) }) { Text(stringResource(R.string.pair_paste)) }
                }
            }
            Panel {
                SectionTitle(stringResource(R.string.settings_console))
                Text(stringResource(R.string.settings_console_help), fontSize = 13.sp, color = Palette.textSoft)
                OutlinedTextField(
                    value = address, onValueChange = { address = it; addressError = false; saved = false; test = TestState.Idle },
                    label = { Text(stringResource(R.string.settings_address)) }, placeholder = { Text("https://192.168.1.20:38742") },
                    isError = addressError, supportingText = if (addressError) { { Text(stringResource(R.string.settings_address_error)) } } else null,
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                )
                val transformation = if (showCodes) VisualTransformation.None else PasswordVisualTransformation()
                OutlinedTextField(
                    value = viewerCode, onValueChange = { viewerCode = it; saved = false; test = TestState.Idle },
                    label = { Text(stringResource(R.string.settings_viewer_code)) },
                    supportingText = { Text(stringResource(R.string.settings_viewer_code_help)) },
                    singleLine = true, visualTransformation = transformation, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                OutlinedTextField(
                    value = pairingCode, onValueChange = { pairingCode = it; saved = false },
                    label = { Text(stringResource(R.string.settings_pairing_code)) },
                    supportingText = { Text(stringResource(R.string.settings_pairing_code_help)) },
                    singleLine = true, visualTransformation = transformation, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                TextButton(onClick = { showCodes = !showCodes }, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(if (showCodes) R.string.settings_hide_codes else R.string.settings_show_codes))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { current()?.let { onSave(it); saved = true } }) { Text(stringResource(R.string.settings_save)) }
                    OutlinedButton(
                        enabled = test != TestState.Running,
                        onClick = { current()?.let { runTest(it) } },
                    ) { Text(stringResource(R.string.settings_test)) }
                }
                if (saved) Text(stringResource(R.string.settings_saved), fontSize = 13.sp, color = Palette.accent)
                when (val current = test) {
                    TestState.Idle -> {}
                    TestState.Running -> Text(stringResource(R.string.settings_testing), fontSize = 13.sp, color = Palette.muted)
                    is TestState.Ok -> ResultBox(true, stringResource(R.string.settings_test_ok), stringResource(R.string.settings_test_ok_devices, current.devices))
                    is TestState.Failed -> when (val error = current.error) {
                        is ApiError.NewCertificate -> TrustCard(error.fingerprint, current.candidate.displayAddress) {
                            // Trusting saves the tested address with its certificate, then tests again.
                            val trusted = current.candidate.copy(pin = error.fingerprint)
                            onSave(trusted); saved = true; runTest(trusted)
                        }
                        else -> ErrorCard(error, forView = true, openSettings = null)
                    }
                }
            }
            if (settings.secure && settings.pin.isNotEmpty()) {
                Panel {
                    SectionTitle(stringResource(R.string.settings_certificate))
                    Text(stringResource(R.string.settings_certificate_text, settings.displayAddress), fontSize = 13.sp, color = Palette.textSoft)
                    Fingerprint(settings.pin)
                    OutlinedButton(onClick = { onSave(settings.copy(pin = "")); test = TestState.Idle }) { Text(stringResource(R.string.settings_certificate_forget)) }
                    Text(stringResource(R.string.settings_certificate_forget_help), fontSize = 12.sp, color = Palette.muted)
                }
            }
            Panel {
                SectionTitle(stringResource(R.string.settings_where_title))
                Text(stringResource(R.string.settings_where_text), fontSize = 13.sp, color = Palette.textSoft)
                Text(stringResource(R.string.settings_security), fontSize = 12.sp, color = Palette.warn)
            }
            val context = LocalContext.current
            val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "" }
            Text(stringResource(R.string.settings_version, version), fontSize = 11.sp, color = Palette.muted, modifier = Modifier.padding(start = 4.dp))
        }
    }
}

// ---------- Formatting ----------

private fun number(value: Double): String =
    if (value == Math.floor(value)) value.toLong().toString() else String.format(Locale.getDefault(), "%.1f", value)

fun bytes(value: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var size = value.toDouble().coerceAtLeast(0.0)
    var unit = 0
    while (size >= 1000 && unit < units.lastIndex) { size /= 1000; unit++ }
    return if (unit == 0) "${size.toLong()} ${units[0]}" else String.format(Locale.getDefault(), "%.1f %s", size, units[unit])
}

@Composable
private fun age(seconds: Long): String {
    val value = seconds.coerceAtLeast(0)
    return when {
        value < 60 -> stringResource(R.string.age_seconds, value)
        value < 3600 -> stringResource(R.string.age_minutes, value / 60)
        value < 86400 -> stringResource(R.string.age_hours, value / 3600)
        else -> stringResource(R.string.age_days, value / 86400)
    }
}

@Composable
private fun duration(seconds: Long): String {
    val days = seconds / 86400
    val hours = (seconds % 86400) / 3600
    val minutes = (seconds % 3600) / 60
    return when {
        days > 0 -> stringResource(R.string.duration_days, days, hours)
        hours > 0 -> stringResource(R.string.duration_hours, hours, minutes)
        else -> stringResource(R.string.age_minutes_plain, minutes)
    }
}

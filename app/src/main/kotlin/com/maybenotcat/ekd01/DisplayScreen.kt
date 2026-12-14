package com.maybenotcat.ekd01

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maybenotcat.ekd01.device.ConnectionState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisplayScreen(model: DisplayViewModel,
                  onSettings: (com.maybenotcat.ekd01.device.ProfileId) -> Unit,
                  onInformation: (com.maybenotcat.ekd01.device.ProfileId) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val discovered by model.scanner.devices.collectAsStateWithLifecycle()
    val scanning by model.scanner.scanning.collectAsStateWithLifecycle()
    val scanError by model.scanner.error.collectAsStateWithLifecycle()
    var showDevices by remember { mutableStateOf(false) }
    var shutdown by remember { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf<com.maybenotcat.ekd01.device.DisplayProfile?>(null) }
    var renaming by remember { mutableStateOf<com.maybenotcat.ekd01.device.DisplayProfile?>(null) }
    var profileName by remember { mutableStateOf("") }
    var permissionsDenied by remember { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        permissionsDenied = result.any { (permission, granted) ->
            permission != Manifest.permission.POST_NOTIFICATIONS && !granted
        }
        if (!permissionsDenied) { showDevices = true; model.scanner.start() }
    }
    val profile = state.profiles.firstOrNull { it.id == state.selected }
    val snapshot = state.snapshots[state.selected]
    val ready = snapshot?.connection?.state == ConnectionState.READY
    val pager = rememberPagerState(initialPage = 1) { 2 }
    val contextDescription = stringResource(R.string.display_options)
    val navigationScope = rememberCoroutineScope()
    LaunchedEffect(pager.currentPage) { model.stopWalk() }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, bottomBar = {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
            NavigationBarItem(selected = pager.currentPage == 1,
                onClick = { navigationScope.launch { pager.animateScrollToPage(1) } },
                icon = { NavigationIcon(NavigationSymbol.RIDE) }, label = { Text(stringResource(R.string.ride_dashboard)) })
            NavigationBarItem(selected = pager.currentPage == 0,
                onClick = { navigationScope.launch { pager.animateScrollToPage(0) } },
                icon = { NavigationIcon(NavigationSymbol.TELEMETRY) }, label = { Text(stringResource(R.string.nav_telemetry)) })
            NavigationBarItem(selected = false, enabled = ready && profile != null,
                onClick = { profile?.let { model.stopWalk(); onSettings(it.id) } },
                icon = { NavigationIcon(NavigationSymbol.SETTINGS) }, label = { Text(stringResource(R.string.nav_settings)) })
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(profile?.name ?: stringResource(R.string.no_display), style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val dot = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        androidx.compose.foundation.Canvas(Modifier.size(6.dp)) { drawCircle(dot) }
                        Text(stringResource(if (ready) R.string.connected else R.string.disconnected),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    }
                }
                FilledTonalButton(onClick = {
                    val requested = if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
                        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
                    permissions.launch(if (Build.VERSION.SDK_INT >= 33)
                        requested + Manifest.permission.POST_NOTIFICATIONS else requested)
                }) { Text(stringResource(R.string.devices)) }
            }
            if (state.profiles.size > 1) LazyRow(contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.profiles.size, key = { state.profiles[it].id.value }) { index ->
                    val entry = state.profiles[index]
                    FilterChip(selected = entry.id == profile?.id,
                        onClick = { model.select(entry.id) }, label = { Text(entry.name) })
                }
            }
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                // A rightward swipe from the ride page reveals extended telemetry.
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    if (profile == null) {
                        MessageCard(stringResource(R.string.devices_empty))
                        Spacer(Modifier.height(12.dp))
                    }
                    if (!ready) {
                        snapshot?.connection?.reason?.let {
                            MessageCard(it, error = true)
                        }
                        if (profile != null) Button(onClick = { model.reconnect(profile.id) }, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                            Text(stringResource(R.string.connect))
                        }
                    }
                    if (permissionsDenied) MessageCard(stringResource(R.string.bluetooth_permission_required), error = true)
                    (state.error ?: scanError)?.let { MessageCard(it, error = true) }
                    if (page == 1) {
                        LiveRideContent(model, profile?.id, ready,
                            onInformation = onInformation, onShutdown = { shutdown = true })
                    } else {
                        Text(stringResource(R.string.extended_telemetry), style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
                        LiveExtendedContent(model, profile?.id)
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
    if (showDevices) ModalBottomSheet(onDismissRequest = { showDevices = false; model.scanner.stop() }) {
        var profileMenu by remember { mutableStateOf<com.maybenotcat.ekd01.device.ProfileId?>(null) }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(stringResource(R.string.devices), style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.pairing_instruction), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            scanError?.let { message -> item { MessageCard(message, error = true) } }
            if (state.profiles.isNotEmpty()) item { SectionTitle(stringResource(R.string.devices_saved)) }
            items(state.profiles.size, key = { "saved:" + state.profiles[it].id.value }) { index ->
                val entry = state.profiles[index]
                SettingsCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            NavigationRow(entry.name, entry.address) { model.select(entry.id); showDevices = false; model.scanner.stop() }
                        }
                        Box {
                            TextButton(onClick = { profileMenu = entry.id }, modifier = Modifier.semantics {
                                contentDescription = contextDescription
                            }) { Text("···", style = MaterialTheme.typography.titleLarge) }
                            DropdownMenu(expanded = profileMenu == entry.id, onDismissRequest = { profileMenu = null }) {
                                DropdownMenuItem(text = { Text(stringResource(if (entry.reconnect) R.string.disconnect else R.string.connect)) },
                                    onClick = { profileMenu = null; if (entry.reconnect) model.disconnect(entry.id) else model.reconnect(entry.id) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.rename_profile)) },
                                    onClick = { profileMenu = null; profileName = entry.name; renaming = entry })
                                DropdownMenuItem(text = { Text(stringResource(R.string.forget_profile)) },
                                    onClick = { profileMenu = null; forgetting = entry })
                            }
                        }
                    }
                }
            }
            item {
                SectionTitle(stringResource(R.string.devices_nearby))
                Button(onClick = { model.scanner.start() }, enabled = !scanning, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.scan))
                }
            }
            if (scanning) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            items(discovered.size, key = { "nearby:" + discovered[it].address }) { index ->
                val entry = discovered[index]
                SettingsCard { NavigationRow(entry.name, entry.address) { model.add(entry); showDevices = false } }
            }
        }
    }
    forgetting?.let { entry -> AlertDialog(onDismissRequest = { forgetting = null },
        title = { Text(stringResource(R.string.forget_profile)) }, text = { Text(stringResource(R.string.forget_profile_confirm, entry.name)) },
        confirmButton = { TextButton(onClick = {
            forgetting = null
            val failed = { model.reportForgetFailure(entry.id) }
            runCatching {
                forgetSystemBond(context, entry.address,
                    forgotten = { model.forget(entry.id) },
                    failed = failed)
            }.onFailure { failed() }
        }) { Text(stringResource(R.string.forget_profile)) } },
        dismissButton = { TextButton(onClick = { forgetting = null }) { Text(stringResource(R.string.close)) } }) }
    renaming?.let { entry -> AlertDialog(onDismissRequest = { renaming = null },
        title = { Text(stringResource(R.string.rename_profile)) },
        text = { OutlinedTextField(value = profileName, onValueChange = { if (it.length <= 64) profileName = it }, singleLine = true) },
        confirmButton = { TextButton(enabled = profileName.isNotBlank(), onClick = { model.rename(entry.id, profileName); renaming = null }) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.close)) } }) }
    if (shutdown && profile != null) AlertDialog(onDismissRequest = { shutdown = false },
        title = { Text(stringResource(R.string.power_off)) }, text = { Text(stringResource(R.string.power_off_confirm)) },
        confirmButton = { TextButton(onClick = { model.shutdown(profile.id); shutdown = false }) { Text(stringResource(R.string.power_off)) } },
        dismissButton = { TextButton(onClick = { shutdown = false }) { Text(stringResource(android.R.string.cancel)) } })
}


/** Only live measurements collect the fast telemetry stream. Navigation,
 * device management and the screen chrome observe connection metadata only. */
@Composable
private fun LiveRideContent(model: DisplayViewModel, id: com.maybenotcat.ekd01.device.ProfileId?, ready: Boolean,
                            onInformation: (com.maybenotcat.ekd01.device.ProfileId) -> Unit, onShutdown: () -> Unit) {
    val readings = remember(model, id) { id?.let { model.telemetry(it) } ?: kotlinx.coroutines.flow.flowOf(null) }
    val data by readings.collectAsStateWithLifecycle(initialValue = null)
    MainReadings(data)
    id?.let { owner -> key(owner) {
        DisposableEffect(owner, ready) { onDispose { model.stopWalk() } }
        RideControls(data?.assist, data?.levels, data?.lights, ready,
            onAssist = { model.assist(owner, it) }, onLights = { model.lights(owner, it) },
            onWalkStart = { model.startWalk(owner) }, onWalkStop = { model.stopWalk() },
            onShutdown = onShutdown)
        Spacer(Modifier.height(12.dp))
        SettingsCard {
            NavigationRow(stringResource(R.string.information), enabled = ready) {
                model.stopWalk(); onInformation(owner)
            }
        }
    } }
}

@Composable
private fun LiveExtendedContent(model: DisplayViewModel, id: com.maybenotcat.ekd01.device.ProfileId?) {
    val readings = remember(model, id) { id?.let { model.telemetry(it) } ?: kotlinx.coroutines.flow.flowOf(null) }
    val data by readings.collectAsStateWithLifecycle(initialValue = null)
    ExtendedReadings(data)
}

package com.maybenotcat.ekd01

import android.Manifest
import android.os.Build
import android.os.SystemClock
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maybenotcat.ekd01.device.ConnectionState
import kotlinx.coroutines.delay

@Composable
fun DisplayScreen(model: DisplayViewModel,
                  onSettings: (com.maybenotcat.ekd01.device.ProfileId) -> Unit,
                  onInformation: (com.maybenotcat.ekd01.device.ProfileId) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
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
        permissionsDenied = result.values.any { !it }
        if (!permissionsDenied) { showDevices = true; model.scanner.start() }
    }
    val profile = state.profiles.firstOrNull { it.id == state.selected }
    val snapshot = state.snapshots[state.selected]
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { delay(500); now = SystemClock.elapsedRealtime() } }
    // The timer triggers expiry without incoming packets. Read the clock again
    // on recomposition so a new packet cannot be newer than the last timer tick.
    val readingTime = maxOf(now, SystemClock.elapsedRealtime())
    val data = snapshot?.takeIf { it.fresh(readingTime) }?.telemetry
    val ready = snapshot?.connection?.state == ConnectionState.READY
    val pager = rememberPagerState(initialPage = 1) { 2 }
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(profile?.name ?: stringResource(R.string.no_display), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = {
                    val requested = if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
                        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
                    permissions.launch(requested)
                }) { Text(stringResource(R.string.devices)) }
            }
            if (state.profiles.size > 1) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.profiles.size, key = { state.profiles[it].id.value }) { index ->
                    val entry = state.profiles[index]
                    FilterChip(selected = entry.id == profile?.id,
                        onClick = { model.select(entry.id) }, label = { Text(entry.name) })
                }
            }
            Text(stringResource(if (ready) R.string.connected else R.string.disconnected))
            if (!ready) snapshot?.connection?.reason?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
                if (profile?.stableIdentity != null) Text(stringResource(R.string.pairing_recovery))
            }
            if (!ready && profile != null) Button(onClick = { model.reconnect(profile.id) }) { Text(stringResource(R.string.connect)) }
            if (permissionsDenied) Text(stringResource(R.string.bluetooth_permission_required), color = MaterialTheme.colorScheme.error)
            (state.error ?: scanError)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                // A rightward swipe from the main page reveals extended telemetry.
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (page == 1) {
                        MainReadings(data)
                        if (profile != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Button(enabled = ready && data != null && data.assist > 0, onClick = { model.assist(profile.id, (data!!.assist - 1).coerceAtLeast(0)) }) { Text("−") }
                                Text("${data?.assist ?: "—"}", style = MaterialTheme.typography.headlineLarge)
                                Button(enabled = ready && data != null && data.assist < data.levels, onClick = { model.assist(profile.id, data!!.assist + 1) }) { Text("+") }
                            }
                            Row { Text(stringResource(R.string.lights)); Switch(checked = data?.lights == true, enabled = ready,
                                onCheckedChange = { model.lights(profile.id, it) }) }
                            TextButton(enabled = ready, onClick = { shutdown = true }) { Text(stringResource(R.string.power_off)) }
                            TextButton(enabled = ready, onClick = {
                                model.stopWalk()
                                onSettings(profile.id)
                            }) { Text(stringResource(R.string.display_settings)) }
                            TextButton(enabled = ready, onClick = {
                                model.stopWalk(); onInformation(profile.id)
                            }) { Text(stringResource(R.string.information)) }
                            val owner = profile.id
                            DisposableEffect(owner, ready) { onDispose { model.stopWalk() } }
                            Surface(color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.fillMaxWidth().pointerInput(owner, ready) {
                                    if (ready) detectTapGestures(onPress = {
                                        model.startWalk(owner)
                                        try { tryAwaitRelease() } finally { model.stopWalk() }
                                    })
                                }) {
                                Text(stringResource(R.string.hold_walk), Modifier.padding(16.dp))
                            }
                        }
                    } else {
                        ExtendedReadings(data)
                    }
                }
            }
        }
    }
    if (showDevices) AlertDialog(onDismissRequest = { showDevices = false; model.scanner.stop() },
        title = { Text(stringResource(R.string.devices)) }, text = {
            LazyColumn {
                item { Text(stringResource(R.string.pairing_instruction)) }
                scanError?.let { message ->
                    item { Text(message, color = MaterialTheme.colorScheme.error) }
                }
                items(state.profiles.size, key = { state.profiles[it].id.value }) { index ->
                    val entry = state.profiles[index]
                    ListItem(headlineContent = { TextButton(onClick = { model.select(entry.id); showDevices = false }) { Text(entry.name) } },
                        supportingContent = { Text(entry.address) },
                        trailingContent = { Column {
                            TextButton(onClick = { if (entry.reconnect) model.disconnect(entry.id) else model.reconnect(entry.id) }) {
                                Text(stringResource(if (entry.reconnect) R.string.disconnect else R.string.connect))
                            }
                            TextButton(onClick = { profileName = entry.name; renaming = entry }) { Text(stringResource(R.string.rename_profile)) }
                            TextButton(onClick = { forgetting = entry }) { Text(stringResource(R.string.forget_profile)) }
                        } })
                }
                if (scanning) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                items(discovered.size) { index -> val entry = discovered[index]
                    TextButton(onClick = { model.add(entry); showDevices = false }) { Text("${entry.name} · ${entry.address}") }
                }
            }
        }, confirmButton = { TextButton(onClick = { model.scanner.start() }) { Text(stringResource(R.string.scan)) } })
    forgetting?.let { entry -> AlertDialog(onDismissRequest = { forgetting = null },
        title = { Text(stringResource(R.string.forget_profile)) }, text = { Text(stringResource(R.string.forget_profile_confirm, entry.name)) },
        confirmButton = { TextButton(onClick = { model.forget(entry.id); forgetting = null }) { Text(stringResource(R.string.forget_profile)) } },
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


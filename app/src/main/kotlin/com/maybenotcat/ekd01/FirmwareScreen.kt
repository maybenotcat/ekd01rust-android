package com.maybenotcat.ekd01

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maybenotcat.ekd01.device.*
import com.maybenotcat.ekd01.protocol.FirmwarePackage
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

/** Transfers belong to the application, not this composable's navigation lifetime. */
@Composable
fun FirmwareScreen(updater: FirmwareUpdater, device: DeviceSnapshot?, onClose: () -> Unit) {
    val state by updater.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var activation by remember { mutableStateOf(false) }
    var cancellation by remember { mutableStateOf(false) }
    val hardware = when (device?.hardware) {
        "CAN" -> FirmwarePackage.Hardware.CAN
        "UART" -> FirmwarePackage.Hardware.UART
        else -> null
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && hardware != null && !state.busy) scope.launch {
            loading = true
            try {
                val candidate = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri).use { input ->
                        requireNotNull(input) { "Cannot open firmware file" }
                        val output = ByteArrayOutputStream()
                        val block = ByteArray(8192)
                        while (true) {
                            val count = input.read(block)
                            if (count < 0) break
                            require(output.size() + count <= FirmwarePackage.MAX_FILE_BYTES) { "Firmware file exceeds the slot size" }
                            output.write(block, 0, count)
                        }
                        FirmwarePackage.parse(output.toByteArray(), hardware)
                    }
                }
                updater.select(candidate)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                updater.fileError(error.message)
            } finally { loading = false }
        }
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenHeader(stringResource(R.string.firmware_update), onClose)
        Text(stringResource(R.string.ota_display_only))
        Text("${device?.hardware ?: "—"} · ${device?.buildId ?: "—"}")
        Text(stringResource(stageLabel(state.stage)), style = MaterialTheme.typography.titleMedium)
        state.buildId?.let { Text("$it · ${state.bytes} B") }
        state.progress?.let { progress ->
            val processing = state.stage == FirmwareStage.VERIFYING || state.stage == FirmwareStage.EXPANDING
            val completed = if (processing) progress.verified else progress.received
            val total = if (processing) progress.imageSize else progress.size
            LinearProgressIndicator(progress = { if (total > 0) completed.toFloat() / total else 0f }, modifier = Modifier.fillMaxWidth())
            Text("$completed / $total B")
            if (state.stage == FirmwareStage.UPLOADING && state.bytesPerSecond > 0) {
                Text(stringResource(R.string.ota_transfer_rate, state.bytesPerSecond / 1024.0, state.remainingSeconds ?: 0))
            }
            if (progress.buildId != state.buildId) Text(stringResource(R.string.ota_previous_image, progress.buildId))
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (loading) CircularProgressIndicator()
        OutlinedButton(enabled = !state.busy && !loading && hardware != null, onClick = { picker.launch(arrayOf("*/*")) }) {
            Text(stringResource(R.string.ota_choose_file))
        }
        Button(enabled = !state.busy && !loading && state.buildId != null && state.stage != FirmwareStage.COMPLETE,
            onClick = updater::upload) { Text(stringResource(R.string.ota_upload_resume)) }
        if (state.stage == FirmwareStage.READY) Button(enabled = !state.busy, onClick = { activation = true }) {
            Text(stringResource(R.string.ota_activate))
        }
        if (state.progress != null && state.stage !in listOf(FirmwareStage.REBOOTING, FirmwareStage.COMPLETE)) {
            OutlinedButton(onClick = { cancellation = true }) { Text(stringResource(R.string.ota_cancel)) }
        }
        Text(stringResource(R.string.ota_resume_hint), style = MaterialTheme.typography.bodyMedium)
    }
    if (activation) AlertDialog(onDismissRequest = { activation = false },
        title = { Text(stringResource(R.string.ota_activate)) }, text = { Text(stringResource(R.string.ota_activate_confirm)) },
        confirmButton = { TextButton(onClick = { activation = false; updater.activate() }) { Text(stringResource(R.string.ota_activate)) } },
        dismissButton = { TextButton(onClick = { activation = false }) { Text(stringResource(R.string.close)) } })
    if (cancellation) AlertDialog(onDismissRequest = { cancellation = false },
        title = { Text(stringResource(R.string.ota_cancel)) }, text = { Text(stringResource(R.string.ota_cancel_confirm)) },
        confirmButton = { TextButton(onClick = { cancellation = false; updater.cancel() }) { Text(stringResource(R.string.ota_cancel)) } },
        dismissButton = { TextButton(onClick = { cancellation = false }) { Text(stringResource(R.string.close)) } })
}

private fun stageLabel(stage: FirmwareStage): Int = when (stage) {
    FirmwareStage.EMPTY -> R.string.ota_empty
    FirmwareStage.SELECTED -> R.string.ota_selected
    FirmwareStage.WAITING -> R.string.ota_waiting
    FirmwareStage.UPLOADING -> R.string.ota_uploading
    FirmwareStage.VERIFYING -> R.string.ota_verifying
    FirmwareStage.EXPANDING -> R.string.ota_expanding
    FirmwareStage.READY -> R.string.ota_ready
    FirmwareStage.REBOOTING -> R.string.ota_rebooting
    FirmwareStage.COMPLETE -> R.string.ota_complete
    FirmwareStage.FAILED -> R.string.ota_failed
}

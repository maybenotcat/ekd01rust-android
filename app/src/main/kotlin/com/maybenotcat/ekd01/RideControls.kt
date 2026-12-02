package com.maybenotcat.ekd01

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun RideControls(assist: Int?, levels: Int?, lights: Boolean?, ready: Boolean, onAssist: (Int) -> Unit, onLights: (Boolean) -> Unit,
                 onWalkStart: () -> Unit, onWalkStop: () -> Unit, onShutdown: () -> Unit) {
    SectionTitle(stringResource(R.string.ride_controls))
    SettingsCard {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ride_assistance), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(assist?.toString() ?: "—", style = MaterialTheme.typography.headlineLarge)
                    Text(levels?.let { "/ $it" } ?: "", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
                }
            }
            val decrease = stringResource(R.string.assist_decrease)
            val increase = stringResource(R.string.assist_increase)
            FilledTonalIconButton(enabled = ready && assist != null && assist > 0,
                onClick = { assist?.let { onAssist(it - 1) } },
                modifier = Modifier.size(56.dp).semantics { contentDescription = decrease }) { Text("−", fontSize = 28.sp) }
            FilledIconButton(enabled = ready && assist != null && levels != null && assist < levels,
                onClick = { assist?.let { onAssist(it + 1) } },
                modifier = Modifier.size(56.dp).semantics { contentDescription = increase }) { Text("+", fontSize = 28.sp) }
        }
        HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)
        ListItem(headlineContent = { Text(stringResource(R.string.lights)) },
            trailingContent = { Switch(checked = lights == true, enabled = ready && lights != null, onCheckedChange = onLights) })
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(shape = RoundedCornerShape(14.dp),
                color = if (ready) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                contentColor = if (ready) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).semantics { if (!ready) disabled() }.pointerInput(ready) {
                    if (ready) detectTapGestures(onPress = {
                        onWalkStart()
                        try { tryAwaitRelease() } finally { onWalkStop() }
                    })
                }) {
                Box(Modifier.defaultMinSize(minHeight = 52.dp).padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.hold_walk), style = MaterialTheme.typography.labelLarge)
                }
            }
            OutlinedButton(enabled = ready, onClick = onShutdown, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.heightIn(min = 52.dp)) { Text(stringResource(R.string.power_off)) }
        }
    }
}

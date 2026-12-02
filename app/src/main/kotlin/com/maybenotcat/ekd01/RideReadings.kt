package com.maybenotcat.ekd01

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maybenotcat.ekd01.protocol.RideUnits
import com.maybenotcat.ekd01.protocol.Telemetry
import com.maybenotcat.ekd01.ui.theme.EKD01Theme
import java.util.Locale

private val RideInk = Color(0xFF142D32)
private val RideMint = Color(0xFF91E5CA)
private val RideSecondary = Color(0xFFCEE0E2)

private fun distance(units: RideUnits, value: Long?, precise: Boolean): String? = value?.let {
    String.format(Locale.getDefault(), if (precise) "%.2f %s" else "%.1f %s",
        if (precise) units.trip(it) else units.odometer(it), units.distanceLabel)
}
private fun decimal(value: Double?, unit: String, digits: Int = 1): String? = value?.let {
    String.format(Locale.getDefault(), "%.${digits}f %s", it, unit)
}

/** A stable layout is retained when a reading becomes unavailable. */
@Composable
fun MainReadings(data: Telemetry?) {
    val units = RideUnits(data?.imperial ?: false)
    Surface(color = RideInk, contentColor = Color.White, shape = RoundedCornerShape(28.dp)) {
        Row(Modifier.fillMaxWidth().padding(22.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            BoxWithConstraints(Modifier.weight(1f)) {
                val speed = units.speed(data?.speedKmh)?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "—"
                val speedSize = (maxWidth.value / (if (speed.length > 4) 3.1f else 2.45f))
                    .coerceIn(40f, 108f) / LocalDensity.current.fontScale.coerceAtLeast(1f)
                Column {
                    Text(stringResource(R.string.ride_speed), color = RideSecondary, style = MaterialTheme.typography.labelLarge)
                    Text(speed,
                        fontSize = speedSize.sp, lineHeight = (speedSize * 1.12f).sp,
                        fontWeight = FontWeight.Medium, letterSpacing = (-3).sp,
                        style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1, softWrap = false)
                    Text(units.speedLabel, color = RideSecondary, style = MaterialTheme.typography.titleMedium)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BatteryGauge(data?.batteryPercent)
                Text(data?.batteryPercent?.let { "$it%" } ?: "—", color = Color.White,
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    MetricPair(stringResource(R.string.power), data?.powerWatts?.let { "$it W" },
        stringResource(R.string.voltage), decimal(data?.voltageVolts, "V"))
    Spacer(Modifier.height(10.dp))
    MetricPair(stringResource(R.string.trip), distance(units, data?.tripMetres, true),
        stringResource(R.string.odometer), distance(units, data?.odometerMetres, false))
    if (data != null && data.error != 0L) {
        Spacer(Modifier.height(12.dp))
        MessageCard(stringResource(R.string.controller_error, data.error and 255), error = true)
    } else if (data != null && RideUnits.serviceDue(data)) {
        Spacer(Modifier.height(12.dp))
        MessageCard(stringResource(R.string.service_due))
    }
}

@Composable
private fun BatteryGauge(percent: Int?) {
    val description = stringResource(R.string.battery) + ": " + (percent?.let { "$it%" } ?: "—")
    Canvas(Modifier.size(42.dp, 82.dp).semantics { contentDescription = description }) {
        val stroke = 2.dp.toPx()
        drawRoundRect(RideSecondary, Offset(1.dp.toPx(), 5.dp.toPx()),
            Size(size.width - 2.dp.toPx(), size.height - 5.dp.toPx()), CornerRadius(7.dp.toPx()), style = Stroke(stroke))
        drawRoundRect(RideSecondary, Offset(size.width * .32f, 0f), Size(size.width * .36f, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
        val gap = 3.dp.toPx()
        val inset = 6.dp.toPx()
        val height = (size.height - 5.dp.toPx() - inset * 2 - gap * 5) / 6
        val color = if (percent != null && percent <= 15) Color(0xFFFFB4AB) else RideMint
        repeat(6) { index ->
            val filled = percent != null && percent > index * (100f / 6)
            drawRoundRect(if (filled) color else Color.White.copy(alpha = .09f),
                Offset(inset, size.height - inset - height - index * (height + gap)),
                Size(size.width - inset * 2, height), CornerRadius(2.dp.toPx()))
        }
    }
}

@Composable
fun ExtendedReadings(data: Telemetry?) {
    val units = RideUnits(data?.imperial ?: false)
    val measurements = listOf(
        stringResource(R.string.current) to decimal(data?.currentAmps, "A", 2),
        stringResource(R.string.power) to data?.powerWatts?.let { "$it W" },
        stringResource(R.string.voltage) to decimal(data?.voltageVolts, "V"),
        stringResource(R.string.battery) to data?.batteryPercent?.let { "$it %" },
        stringResource(R.string.cadence) to data?.cadenceRpm?.let { "$it rpm" },
        stringResource(R.string.range) to units.range(data?.rangeRaw)?.let { decimal(it, units.distanceLabel) },
        stringResource(R.string.motor_temperature) to data?.motorCelsius?.let { "$it °C" },
        stringResource(R.string.controller_temperature) to data?.controllerCelsius?.let { "$it °C" },
        stringResource(R.string.trip) to distance(units, data?.tripMetres, true),
        stringResource(R.string.odometer) to distance(units, data?.odometerMetres, false),
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        measurements.chunked(2).forEach { pair -> MetricPair(pair[0].first, pair[0].second, pair[1].first, pair[1].second) }
    }
}

@Composable
private fun MetricPair(firstLabel: String, firstValue: String?, secondLabel: String, secondValue: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetricTile(firstLabel, firstValue, Modifier.weight(1f))
        MetricTile(secondLabel, secondValue, Modifier.weight(1f))
    }
}

@Composable
private fun MetricTile(label: String, value: String?, modifier: Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value ?: "—", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun sample() = Telemetry(active = true, motorProtocol = 0, deviceTick = 0,
    speedKmh = 25.3, powerWatts = 742, voltageVolts = 52.7, currentAmps = 14.08,
    batteryPercent = 78, assist = 5, levels = 9, lights = false, tripMetres = 12340,
    odometerMetres = 321000, rangeRaw = 2660, cadenceRpm = 85, motorCelsius = 48,
    controllerCelsius = 36, error = 0, sinceServiceMetres = 15000, serviceIntervalKm = 500)

@Preview(name = "Dashboard light", locale = "en", widthDp = 360)
@Composable
private fun MainReadingsPreview() = EKD01Theme(darkTheme = false) {
    Surface(color = MaterialTheme.colorScheme.background) { Column(Modifier.padding(16.dp)) { MainReadings(sample()) } }
}
@Preview(name = "Dashboard dark / large text", locale = "ru", fontScale = 1.3f, widthDp = 360)
@Composable
private fun DarkReadingsPreview() = EKD01Theme(darkTheme = true) {
    Surface(color = MaterialTheme.colorScheme.background) { Column(Modifier.padding(16.dp)) { MainReadings(sample()) } }
}
@Preview(name = "Extended", locale = "ru", widthDp = 360)
@Composable
private fun ExtendedReadingsPreview() = EKD01Theme(darkTheme = false) {
    Surface(color = MaterialTheme.colorScheme.background) { Column(Modifier.padding(16.dp)) { ExtendedReadings(sample()) } }
}
@Preview(name = "Unavailable", locale = "en", widthDp = 360)
@Composable
private fun MissingReadingsPreview() = EKD01Theme(darkTheme = false) {
    Surface(color = MaterialTheme.colorScheme.background) { Column(Modifier.padding(16.dp)) { MainReadings(null) } }
}

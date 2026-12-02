package com.maybenotcat.ekd01

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maybenotcat.ekd01.protocol.RideUnits
import com.maybenotcat.ekd01.protocol.Telemetry
import java.util.Locale

private fun distance(units: RideUnits, value: Long?, precise: Boolean): String? = value?.let {
    String.format(Locale.getDefault(), if (precise) "%.2f %s" else "%.1f %s",
        if (precise) units.trip(it) else units.odometer(it), units.distanceLabel)
}

/** Stateless measurements are shared by the live screen and IDE previews. */
@Composable
fun MainReadings(data: Telemetry?) {
    val units = RideUnits(data?.imperial ?: false)
    Text(units.speed(data?.speedKmh)?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "—", fontSize = 76.sp)
    Text(units.speedLabel, style = MaterialTheme.typography.titleMedium)
    Metric(stringResource(R.string.battery), data?.batteryPercent?.let { "$it %" })
    Metric(stringResource(R.string.power), data?.powerWatts?.let { "$it W" })
    Metric(stringResource(R.string.voltage), data?.voltageVolts?.let { String.format(Locale.getDefault(), "%.1f V", it) })
    Metric(stringResource(R.string.trip), distance(units, data?.tripMetres, true))
    Metric(stringResource(R.string.odometer), distance(units, data?.odometerMetres, false))
    if (data != null && data.error != 0L) Text(stringResource(R.string.controller_error, data.error and 255), color = MaterialTheme.colorScheme.error)
    else if (data != null && RideUnits.serviceDue(data)) Text(stringResource(R.string.service_due), color = MaterialTheme.colorScheme.tertiary)
}

@Composable
fun ExtendedReadings(data: Telemetry?) {
    val units = RideUnits(data?.imperial ?: false)
    Text(stringResource(R.string.extended_telemetry), style = MaterialTheme.typography.titleLarge)
    Metric(stringResource(R.string.trip), distance(units, data?.tripMetres, true))
    Metric(stringResource(R.string.range), units.range(data?.rangeRaw)?.let { String.format(Locale.getDefault(), "%.1f %s", it, units.distanceLabel) })
    Metric(stringResource(R.string.battery), data?.batteryPercent?.let { "$it %" })
    Metric(stringResource(R.string.current), data?.currentAmps?.let { String.format(Locale.getDefault(), "%.2f A", it) })
    Metric(stringResource(R.string.cadence), data?.cadenceRpm?.let { "$it rpm" })
    Metric(stringResource(R.string.motor_temperature), data?.motorCelsius?.let { "$it °C" })
    Metric(stringResource(R.string.controller_temperature), data?.controllerCelsius?.let { "$it °C" })
}

@Composable
private fun Metric(label: String, value: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f))
        Text(value ?: "—", style = MaterialTheme.typography.titleMedium)
    }
}

private fun sample() = Telemetry(active = true, motorProtocol = 0, deviceTick = 0,
    speedKmh = 25.3, powerWatts = 742, voltageVolts = 52.7, currentAmps = 14.08,
    batteryPercent = 78, assist = 5, levels = 9, lights = false, tripMetres = 12340,
    odometerMetres = 321000, rangeRaw = 2660, cadenceRpm = 85, motorCelsius = 48,
    controllerCelsius = 36, error = 0, sinceServiceMetres = 15000, serviceIntervalKm = 500)

@Preview(name = "Dashboard EN", locale = "en", widthDp = 360)
@Preview(name = "Dashboard RU large text", locale = "ru", fontScale = 1.3f, widthDp = 360)
@Composable
private fun MainReadingsPreview() = MaterialTheme {
    Surface { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { MainReadings(sample()) } }
}

@Preview(name = "Extended RU", locale = "ru", widthDp = 360)
@Composable
private fun ExtendedReadingsPreview() = MaterialTheme {
    Surface { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { ExtendedReadings(sample()) } }
}

@Preview(name = "Unavailable EN", locale = "en", widthDp = 360)
@Composable
private fun MissingReadingsPreview() = MaterialTheme {
    Surface { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { ExtendedReadings(null) } }
}

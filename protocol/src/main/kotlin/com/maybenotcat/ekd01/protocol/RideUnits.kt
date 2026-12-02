package com.maybenotcat.ekd01.protocol

import kotlin.math.roundToLong

/** Match the display's integer conversion and truncation. Wire data stays SI. */
class RideUnits(val imperial: Boolean) {
    val speedLabel: String get() = if (imperial) "mph" else "km/h"
    val distanceLabel: String get() = if (imperial) "mi" else "km"
    private fun convert(value: Long): Long = if (imperial) value * 621371L / 1000000L else value
    fun speed(kmh: Double?): Double? = kmh?.let { convert((it * 100).roundToLong()) / 10 / 10.0 }
    fun trip(metres: Long): Double = convert(metres) / 10 / 100.0
    fun odometer(metres: Long): Double = convert(metres) / 100 / 10.0
    fun range(raw: Int?): Double? = raw?.let { convert(it.toLong()) / 10 / 10.0 }
    companion object {
        fun serviceDue(data: Telemetry): Boolean = data.serviceIntervalKm != 0L && data.sinceServiceMetres / 1000 >= data.serviceIntervalKm
    }
}

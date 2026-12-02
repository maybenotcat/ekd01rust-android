package com.maybenotcat.ekd01

import com.maybenotcat.ekd01.protocol.BbsField
import com.maybenotcat.ekd01.protocol.BbsParameter
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringArrayResource

internal enum class BbsPage(val label: Int) {
    GENERAL(R.string.bbs_general), SENSORS(R.string.bbs_sensors), PAS(R.string.bbs_pas),
    THROTTLE(R.string.bbs_throttle), SHIFT(R.string.bbs_shift), OTHER(R.string.bbs_other),
    STANDARD(R.string.bbs_standard), SPORT(R.string.bbs_sport), TOOLS(R.string.bbs_tools), INFORMATION(R.string.information),
}
internal fun BbsField.page(): BbsPage = when (this) {
    BbsField.MAX_CURRENT, BbsField.CURRENT_RAMP, BbsField.MAX_VOLTAGE, BbsField.LOW_VOLTAGE,
    BbsField.MAX_SPEED, BbsField.WHEEL, BbsField.WHEEL_SIGNALS -> BbsPage.GENERAL
    BbsField.SPEED_SENSOR, BbsField.SHIFT_SENSOR, BbsField.WALK_ENABLED, BbsField.TEMPERATURE_SENSORS,
    BbsField.LIGHTS_MODE, BbsField.PRETENSION, BbsField.PRETENSION_CUTOFF -> BbsPage.SENSORS
    BbsField.PAS_START, BbsField.PAS_STOP, BbsField.KEEP_CURRENT, BbsField.KEEP_CADENCE -> BbsPage.PAS
    BbsField.THROTTLE_START, BbsField.THROTTLE_END, BbsField.THROTTLE_START_PERCENT,
    BbsField.THROTTLE_SPEED_MODE, BbsField.THROTTLE_SPEED_PERCENT -> BbsPage.THROTTLE
    BbsField.SHIFT_DURATION, BbsField.SHIFT_THRESHOLD -> BbsPage.SHIFT
    else -> BbsPage.OTHER
}
internal fun BbsField.label(): Int = when (this) {
    BbsField.UNITS -> R.string.bbs_field_units
    BbsField.MAX_CURRENT -> R.string.bbs_field_max_current
    BbsField.CURRENT_RAMP -> R.string.bbs_field_current_ramp
    BbsField.MAX_VOLTAGE -> R.string.bbs_field_max_voltage
    BbsField.LOW_VOLTAGE -> R.string.bbs_field_low_voltage
    BbsField.MAX_SPEED -> R.string.bbs_field_max_speed
    BbsField.SPEED_SENSOR -> R.string.bbs_field_speed_sensor
    BbsField.SHIFT_SENSOR -> R.string.bbs_field_shift_sensor
    BbsField.WALK_ENABLED -> R.string.bbs_field_walk_enabled
    BbsField.TEMPERATURE_SENSORS -> R.string.bbs_field_temperature_sensors
    BbsField.LIGHTS_MODE -> R.string.bbs_field_lights_mode
    BbsField.PRETENSION -> R.string.bbs_field_pretension
    BbsField.PRETENSION_CUTOFF -> R.string.bbs_field_pretension_cutoff
    BbsField.WHEEL -> R.string.bbs_field_wheel
    BbsField.WHEEL_SIGNALS -> R.string.bbs_field_wheel_signals
    BbsField.PAS_START -> R.string.bbs_field_pas_start
    BbsField.PAS_STOP -> R.string.bbs_field_pas_stop
    BbsField.KEEP_CURRENT -> R.string.bbs_field_keep_current
    BbsField.KEEP_CADENCE -> R.string.bbs_field_keep_cadence
    BbsField.THROTTLE_START -> R.string.bbs_field_throttle_start
    BbsField.THROTTLE_END -> R.string.bbs_field_throttle_end
    BbsField.THROTTLE_START_PERCENT -> R.string.bbs_field_throttle_start_percent
    BbsField.THROTTLE_SPEED_MODE -> R.string.bbs_field_throttle_speed_mode
    BbsField.THROTTLE_SPEED_PERCENT -> R.string.bbs_field_throttle_speed_percent
    BbsField.SHIFT_DURATION -> R.string.bbs_field_shift_duration
    BbsField.SHIFT_THRESHOLD -> R.string.bbs_field_shift_threshold
    BbsField.WALK_DATA -> R.string.bbs_field_walk_data
    BbsField.MODE_SELECTION -> R.string.bbs_field_mode_selection
    BbsField.STARTUP_LEVEL -> R.string.bbs_field_startup_level
    BbsField.LEGACY_DISPLAY -> R.string.bbs_field_legacy_display
    BbsField.PAS -> R.string.bbs_field_pas
    BbsField.THROTTLE -> R.string.bbs_field_throttle
    BbsField.CRUISE -> R.string.bbs_field_cruise
    BbsField.VARIABLE_PAS -> R.string.bbs_field_variable_pas
    BbsField.TORQUE_PAS -> R.string.bbs_field_torque_pas
    BbsField.OVERRIDE_CADENCE -> R.string.bbs_field_override_cadence
    BbsField.OVERRIDE_SPEED -> R.string.bbs_field_override_speed
    BbsField.LEVEL_CURRENT -> R.string.bbs_field_level_current
    BbsField.LEVEL_THROTTLE -> R.string.bbs_field_level_throttle
    BbsField.LEVEL_CADENCE -> R.string.bbs_field_level_cadence
    BbsField.LEVEL_SPEED -> R.string.bbs_field_level_speed
    BbsField.TORQUE_AMPLIFICATION -> R.string.bbs_field_torque_amplification
}
internal fun BbsField.scale(): Int = when (this) {
    BbsField.MAX_VOLTAGE -> 100
    BbsField.WHEEL, BbsField.TORQUE_AMPLIFICATION -> 10
    else -> 1
}

@Composable
internal fun bbsChoices(field: BbsField): Array<String>? {
    val resource = when (field) {
        BbsField.UNITS -> R.array.bbs_unit_options
        BbsField.TEMPERATURE_SENSORS -> R.array.bbs_temperature_options
        BbsField.LIGHTS_MODE -> R.array.bbs_lights_options
        BbsField.THROTTLE_SPEED_MODE -> R.array.bbs_throttle_options
        BbsField.WALK_DATA -> R.array.bbs_walk_options
        BbsField.MODE_SELECTION -> R.array.bbs_mode_options
        else -> return null
    }
    return stringArrayResource(resource)
}
@Composable
internal fun bbsValue(parameter: BbsParameter): String {
    bbsChoices(parameter.field)?.getOrNull(parameter.value)?.let { return it }
    val field = parameter.field
    val multiplier = if (field == BbsField.PAS_STOP) 10 else 1
    val value = (parameter.value * multiplier).toBigDecimal().divide(field.scale().toBigDecimal()).stripTrailingZeros().toPlainString()
    val suffix = when (field) {
        BbsField.MAX_CURRENT -> " A"
        BbsField.CURRENT_RAMP -> " A/s"
        BbsField.MAX_VOLTAGE, BbsField.LOW_VOLTAGE -> " V"
        BbsField.MAX_SPEED, BbsField.PRETENSION_CUTOFF -> " km/h"
        BbsField.WHEEL -> " in"
        BbsField.THROTTLE_START, BbsField.THROTTLE_END -> " mV"
        BbsField.PAS_STOP, BbsField.SHIFT_DURATION -> " ms"
        BbsField.KEEP_CADENCE -> " rpm"
        BbsField.KEEP_CURRENT, BbsField.THROTTLE_START_PERCENT, BbsField.THROTTLE_SPEED_PERCENT,
        BbsField.SHIFT_THRESHOLD, BbsField.LEVEL_CURRENT, BbsField.LEVEL_THROTTLE,
        BbsField.LEVEL_CADENCE, BbsField.LEVEL_SPEED -> " %"
        BbsField.TORQUE_AMPLIFICATION -> "×"
        else -> ""
    }
    return value + suffix
}

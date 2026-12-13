package com.maybenotcat.ekd01

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object Main : NavKey
@Serializable data class DisplaySettingsRoute(val profile: String) : NavKey
@Serializable data class InformationRoute(val profile: String) : NavKey
@Serializable data class BatteryRoute(val profile: String) : NavKey
@Serializable data class ClientsRoute(val profile: String) : NavKey
@Serializable data class CanMotorRoute(val profile: String) : NavKey
@Serializable data class UartMotorRoute(val profile: String, val protocol: Int) : NavKey
@Serializable data class StockBafangRoute(val profile: String) : NavKey
@Serializable data class BbsMotorRoute(val profile: String) : NavKey
@Serializable data class FirmwareRoute(val profile: String) : NavKey

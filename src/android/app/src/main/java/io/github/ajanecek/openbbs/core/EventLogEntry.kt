/*
 * OpenBBS Tool for Android
 *
 * Copyright (C) Alex Janecek, 2026.
 * Ported from the bbs-fw configuration tool, Copyright (C) Daniel Nilsson, 2022.
 *
 * Released under the GPL License, Version 3
 */
package io.github.ajanecek.openbbs.core

import java.util.Locale

enum class LogLevel { Info, Warning, Error }

class EventLogEntry(val event: Int, val data: Int?, val timestampMs: Long = System.currentTimeMillis()) {
    val level: LogLevel
    val message: String

    init {
        var lvl = if (event in 64..127) LogLevel.Error else LogLevel.Info
        val d = data ?: 0
        message = when (event) {
            1 -> "Motor initialization successful."
            2 -> "Successfully read configuration from eeprom."
            3 -> { lvl = LogLevel.Warning; "Configuration reset performed." }
            4 -> "Configuration successfully written to eeprom."
            5 -> "Reading configuration from eeprom."
            6 -> "Writing configuration to eeprom."
            7 -> "Reading persisted state from eeprom."
            8 -> "Successfully read persisted state from eeprom."
            9 -> "Writing persisted stated to eeprom."
            10 -> "Persisted state successfully written to eeprom."

            64 -> "Failed to perform motor controller initialization."
            65 -> "Failed to set motor target speed on motor controller."
            66 -> "Failed to set motor target current on motor controller."
            67 -> "Failed to read status from motor controller."
            68 -> "Failed to read current from motor controller."
            69 -> "Failed to read voltage from motor controller."
            70 -> "Failed to read data from eeprom."
            71 -> "Failed to write data to eeprom."
            72 -> "Failed to erase eeprom before writing data."
            73 -> "Data read from eeprom is of the wrong version."
            74 -> "Failed to verify checksum on data read from eeprom."
            75 -> "Invalid throttle reading, below low limit, check throttle."
            76 -> "Invalid throttle reading, above high limit, check throttle."
            77 -> "Software reset by watchdog, software error."
            78 -> "Message received with invalid checksum."
            79 -> "Invalid message received on serial port, discarded."
            80 -> "Stored configuration contains invalid values, configuration reset to defaults."

            128 -> "Motor target current changed to $d%."
            129 -> "Motor target speed changed to $d%."
            130 -> {
                lvl = if (d != 0) LogLevel.Error else LogLevel.Info
                "Motor controller status changed to 0x${String.format(Locale.US, "%X", d and 0xffff)}."
            }
            131 -> "Assist level changed to $d."
            132 -> "Operation mode changed to $d."
            133 -> "Max wheel speed changed to $d rpm."
            134 -> "Lights status changed to $d."
            135 -> "Temperature, motor=${((d shr 8) and 0xff).toByte()}C, controller=${(d and 0xff).toByte()}C."
            136 -> if (d != 0) { lvl = LogLevel.Warning; "Thermal limiting activated, reducing power." } else "Thermal limiting deactivated."
            137 -> if (d != 0) "Speed limiting activated." else "Speed limiting deactivated."
            138 -> "Requesting to configure max current on motor controller mcu, adc=$d."
            139 -> "Max current configured on motor controller mcu, response was adc=$d."
            140 -> "Main loop, interval=${d}ms."
            141 -> "Throttle adc, value=$d."
            142 -> if (d != 0) "Low voltage limiting activated, voltage=${String.format(Locale.US, "%.1f", d / 100f)}" else "Low voltage limiting deactivated."
            143 -> if (d != 0) "Shift sensor power ramp started." else "Shift sensor power ramp ended."
            144 -> if (d != 0) "BBSHD motor with PTC thermistor detected." else "BBSHD motor with NTC thermistor detected."
            145 -> "Battery voltage reading, value=${d / 100f}V."
            146 -> "Battery voltage calibration updated, adc_steps_per_volt=${d / 100f}."
            147 -> "Torque adc, value=$d."
            148 -> "Torque sensor calibrated, adc_bias=$d."
            else -> if (data != null) "Unknown ($event, value=$data)" else "Unknown ($event)"
        }
        level = lvl
    }
}

/*
 * OpenBBS Tool for Android
 *
 * Copyright (C) Alex Janecek, 2026.
 * Ported from the bbs-fw configuration tool, Copyright (C) Daniel Nilsson, 2022.
 *
 * Released under the GPL License, Version 3
 */
package io.github.ajanecek.openbbs.core

import kotlin.math.roundToInt

enum class Controller(val id: Int) {
    Unknown(0), BBSHD(1), BBS02(2);

    companion object {
        fun fromId(id: Int) = entries.firstOrNull { it.id == id } ?: Unknown
        fun fromName(name: String) = entries.firstOrNull { it.name == name } ?: Unknown
    }
}

enum class AssistModeSelect(val id: Int, val label: String) {
    Off(0, "Off"),
    Standard(1, "Sport Button"),
    Lights(2, "Lights Button"),
    BrakesOnBoot(13, "Brakes @ Power On"),
    Pas0AndLights(3, "PAS 0 + Lights Button"),
    Pas1AndLights(4, "PAS 1 + Lights Button"),
    Pas2AndLights(5, "PAS 2 + Lights Button"),
    Pas3AndLights(6, "PAS 3 + Lights Button"),
    Pas4AndLights(7, "PAS 4 + Lights Button"),
    Pas5AndLights(8, "PAS 5 + Lights Button"),
    Pas6AndLights(9, "PAS 6 + Lights Button"),
    Pas7AndLights(10, "PAS 7 + Lights Button"),
    Pas8AndLights(11, "PAS 8 + Lights Button"),
    Pas9AndLights(12, "PAS 9 + Lights Button");

    companion object {
        fun fromId(id: Int) = entries.firstOrNull { it.id == id } ?: Off
    }
}

enum class ThrottleGlobalSpeedLimit(val id: Int, val label: String) {
    Disabled(0, "Disabled"), Enabled(1, "Enabled"), StandardLevels(2, "Standard Levels");

    companion object {
        fun fromId(id: Int) = entries.firstOrNull { it.id == id } ?: Disabled
    }
}

enum class TemperatureSensor(val id: Int) {
    Disabled(0), Controller(1), Motor(2), All(3);

    companion object {
        fun fromId(id: Int) = entries.firstOrNull { it.id == id } ?: Disabled
    }
}

enum class WalkModeData(val id: Int, val label: String) {
    Speed(0, "Speed"),
    Temperature(1, "Temperature (C)"),
    RequestedPower(2, "Requested Power (%)"),
    BatteryPercent(3, "Battery Level (%)");

    companion object {
        fun fromId(id: Int) = entries.firstOrNull { it.id == id } ?: Speed
    }
}

enum class LightsMode(val id: Int, val label: String) {
    Default(0, "Default"), Disabled(1, "Disabled"), AlwaysOn(2, "Always On"), BrakeLight(3, "Brake Light");

    companion object {
        fun fromId(id: Int) = entries.firstOrNull { it.id == id } ?: Default
    }
}

enum class PretensionMode(val id: Int, val label: String) {
    Coast(0, "Coasting"), Backpedal(1, "Backpedal");

    companion object {
        fun fromId(id: Int) = entries.firstOrNull { it.id == id } ?: Coast
    }
}

enum class Feature { ShiftSensor, ControllerTemperatureSensor, MotorTemperatureSensor }

object AssistFlags {
    const val PAS = 0x01
    const val THROTTLE = 0x02
    const val CRUISE = 0x04
    const val PAS_VARIABLE = 0x08
    // Torque sensor assist of bbs-fw for TSDZ2, not supported. Only known in order to refuse it.
    const val PAS_TORQUE = 0x10
    const val CADENCE_OVERRIDE = 0x20
    const val SPEED_OVERRIDE = 0x40

    // Names used in configuration files, same as the Windows tool.
    val names = listOf(
        PAS to "Pas", THROTTLE to "Throttle", CRUISE to "Cruise", PAS_VARIABLE to "PasVariable",
        PAS_TORQUE to "PasTorque", CADENCE_OVERRIDE to "CadenceOverride", SPEED_OVERRIDE to "SpeedOverride"
    )
}

enum class AssistBaseType(val label: String) {
    Disabled("Motor Disabled"), Pas("PAS"), Throttle("Throttle"), Cruise("Cruise")
}

enum class AssistPasVariant(val label: String) {
    Cadence("Cadence"), Variable("Variable")
}

data class AssistLevel(
    val type: Int = 0,
    val maxCurrentPercent: Int = 0,
    val maxThrottlePercent: Int = 0,
    val maxCadencePercent: Int = 0,
    val maxSpeedPercent: Int = 0,
    val torqueAmplificationFactor: Float = 0f
) {
    private fun has(flag: Int) = (type and flag) != 0

    val baseType: AssistBaseType
        get() = when {
            has(AssistFlags.PAS) -> AssistBaseType.Pas
            has(AssistFlags.THROTTLE) -> AssistBaseType.Throttle
            has(AssistFlags.CRUISE) -> AssistBaseType.Cruise
            else -> AssistBaseType.Disabled
        }

    val pasVariant: AssistPasVariant
        get() = when {
            has(AssistFlags.PAS_VARIABLE) -> AssistPasVariant.Variable
            else -> AssistPasVariant.Cadence
        }

    val isThrottleEnabled get() = has(AssistFlags.THROTTLE)
    val isCadenceOverride get() = has(AssistFlags.CADENCE_OVERRIDE)
    val isSpeedOverride get() = has(AssistFlags.SPEED_OVERRIDE)

    private fun withFlag(flag: Int, on: Boolean) = copy(type = if (on) type or flag else type and flag.inv())

    // Same side effects as the Windows tool when the type of a level is changed.
    fun withBaseType(value: AssistBaseType): AssistLevel {
        if (value == baseType) return this
        val base = AssistFlags.PAS or AssistFlags.THROTTLE or AssistFlags.CRUISE
        val variants = AssistFlags.PAS_TORQUE or AssistFlags.PAS_VARIABLE
        val overrides = AssistFlags.CADENCE_OVERRIDE or AssistFlags.SPEED_OVERRIDE
        var t = type and base.inv()
        return when (value) {
            AssistBaseType.Disabled -> copy(
                type = t and variants.inv() and overrides.inv(),
                maxCurrentPercent = 0, maxThrottlePercent = 0, maxSpeedPercent = 0, torqueAmplificationFactor = 0f
            )
            AssistBaseType.Throttle -> copy(
                type = (t or AssistFlags.THROTTLE) and variants.inv() and overrides.inv(),
                maxCurrentPercent = 0, torqueAmplificationFactor = 0f
            )
            AssistBaseType.Pas -> copy(type = t or AssistFlags.PAS, maxThrottlePercent = 0)
            AssistBaseType.Cruise -> copy(type = t or AssistFlags.CRUISE)
        }
    }

    fun withPasVariant(value: AssistPasVariant): AssistLevel {
        if (value == pasVariant && !has(AssistFlags.PAS_TORQUE)) return this
        val variants = AssistFlags.PAS_TORQUE or AssistFlags.PAS_VARIABLE
        val overrides = AssistFlags.CADENCE_OVERRIDE or AssistFlags.SPEED_OVERRIDE
        val t = type and variants.inv()
        return when (value) {
            AssistPasVariant.Variable -> copy(
                type = (t or AssistFlags.PAS_VARIABLE) and AssistFlags.THROTTLE.inv() and overrides.inv(),
                torqueAmplificationFactor = 0f, maxThrottlePercent = 0
            )
            AssistPasVariant.Cadence -> copy(type = t, torqueAmplificationFactor = 0f)
        }
    }

    fun withThrottleEnabled(on: Boolean) = withFlag(AssistFlags.THROTTLE, on)
    fun withCadenceOverride(on: Boolean) = withFlag(AssistFlags.CADENCE_OVERRIDE, on)
    fun withSpeedOverride(on: Boolean) = withFlag(AssistFlags.SPEED_OVERRIDE, on)
}

class ValidationException(message: String) : Exception(message)

data class Configuration(
    val target: Controller = Controller.Unknown,

    val useFreedomUnits: Boolean = false,

    // global
    val maxCurrentAmps: Int = 0,
    val currentRampAmpsSecond: Int = 0,
    val maxBatteryVolts: Float = 0f,
    val lowCutoffVolts: Int = 0,
    val maxSpeedKph: Int = 0,

    // externals
    val useSpeedSensor: Boolean = false,
    val useShiftSensor: Boolean = false,
    val usePushWalk: Boolean = false,
    val usePretension: Boolean = false,
    val pretensionSpeedCutoffKph: Int = 0,
    val pretensionCurrentPercent: Int = DEFAULT_PRETENSION_CURRENT_PERCENT,
    val pretensionMode: PretensionMode = PretensionMode.Coast,
    val useTemperatureSensor: TemperatureSensor = TemperatureSensor.All,

    val lightsMode: LightsMode = LightsMode.Default,

    // speed sensor
    val wheelSizeInch: Float = 0f,
    val numWheelSensorSignals: Int = 0,

    // pas options
    val pasStartDelayPulses: Int = 0,
    val pasStopDelayMilliseconds: Int = 0,
    val pasKeepCurrentPercent: Int = 0,
    val pasKeepCurrentCadenceRpm: Int = 0,

    // throttle options
    val throttleStartMillivolts: Int = 0,
    val throttleEndMillivolts: Int = 0,
    val throttleStartPercent: Int = 0,
    val throttleGlobalSpeedLimit: ThrottleGlobalSpeedLimit = ThrottleGlobalSpeedLimit.Disabled,
    val throttleGlobalSpeedLimitPercent: Int = 0,

    // shift interrupt options
    val shiftInterruptDuration: Int = 0,
    val shiftInterruptCurrentThresholdPercent: Int = 0,
    val shiftSensorDebounceMilliseconds: Int = DEFAULT_SHIFT_SENSOR_DEBOUNCE_MS,

    // misc
    val walkModeDataDisplay: WalkModeData = WalkModeData.Speed,

    // assist options
    val assistModeSelection: AssistModeSelect = AssistModeSelect.Off,
    val assistStartupLevel: Int = 0,

    val standardAssistLevels: List<AssistLevel> = List(NUM_LEVELS) { AssistLevel() },
    val sportAssistLevels: List<AssistLevel> = List(NUM_LEVELS) { AssistLevel() }
) {
    val maxCurrentLimitAmps: Int
        get() = when (target) {
            Controller.BBSHD -> 33
            Controller.BBS02 -> 30
            Controller.Unknown -> 50
        }

    fun isFeatureSupported(feature: Feature): Boolean {
        if (target == Controller.Unknown) return true
        return when (feature) {
            Feature.ShiftSensor -> target == Controller.BBSHD || target == Controller.BBS02
            Feature.ControllerTemperatureSensor -> target == Controller.BBSHD || target == Controller.BBS02
            Feature.MotorTemperatureSensor -> target == Controller.BBSHD
        }
    }

    val temperatureSensorOptions: List<TemperatureSensor>
        get() {
            val contr = isFeatureSupported(Feature.ControllerTemperatureSensor)
            val motor = isFeatureSupported(Feature.MotorTemperatureSensor)
            return buildList {
                add(TemperatureSensor.Disabled)
                if (contr) add(TemperatureSensor.Controller)
                if (motor) add(TemperatureSensor.Motor)
                if (contr && motor) add(TemperatureSensor.All)
            }
        }

    /** Controller type is unknown for files saved by older versions, never replace a known type with unknown. */
    fun withTarget(newTarget: Controller): Configuration =
        if (newTarget == Controller.Unknown) this else copy(target = newTarget).normalized()

    /** Replace all settings with [other], keeping the known controller type if [other] does not have one. */
    fun updatedFrom(other: Configuration): Configuration =
        other.copy(target = if (other.target != Controller.Unknown) other.target else target).normalized()

    private fun normalized(): Configuration {
        if (target == Controller.Unknown) return this
        // Controllers without motor temperature sensor, selecting only the motor sensor
        // would silently disable all thermal protection.
        if (!isFeatureSupported(Feature.MotorTemperatureSensor)) {
            val sensor = if (isFeatureSupported(Feature.ControllerTemperatureSensor))
                TemperatureSensor.fromId(useTemperatureSensor.id and TemperatureSensor.Controller.id)
            else TemperatureSensor.Disabled
            return copy(useTemperatureSensor = sensor)
        }
        return this
    }

    fun toBuffer(): ByteArray {
        val w = Writer()
        w.bool(useFreedomUnits)

        w.u8(maxCurrentAmps)
        w.u8(currentRampAmpsSecond)
        w.u16((maxBatteryVolts * 100).roundToInt())
        w.u8(lowCutoffVolts)
        w.u8(maxSpeedKph)

        w.bool(useSpeedSensor)
        w.bool(useShiftSensor)
        w.bool(usePushWalk)
        w.u8(useTemperatureSensor.id)
        w.u8(lightsMode.id)
        w.bool(usePretension)
        w.u8(pretensionSpeedCutoffKph)
        w.u8(pretensionCurrentPercent)
        w.u8(pretensionMode.id)

        w.u16((wheelSizeInch * 10).roundToInt())
        w.u8(numWheelSensorSignals)

        w.u8(pasStartDelayPulses)
        w.u8(pasStopDelayMilliseconds / 10)
        w.u8(pasKeepCurrentPercent)
        w.u8(pasKeepCurrentCadenceRpm)

        w.u16(throttleStartMillivolts)
        w.u16(throttleEndMillivolts)
        w.u8(throttleStartPercent)
        w.u8(throttleGlobalSpeedLimit.id)
        w.u8(throttleGlobalSpeedLimitPercent)

        w.u16(shiftInterruptDuration)
        w.u8(shiftInterruptCurrentThresholdPercent)
        w.u8(shiftSensorDebounceMilliseconds)

        w.u8(walkModeDataDisplay.id)

        w.u8(assistModeSelection.id)
        w.u8(assistStartupLevel)

        for (l in standardAssistLevels + sportAssistLevels) {
            w.u8(l.type)
            w.u8(l.maxCurrentPercent)
            w.u8(l.maxThrottlePercent)
            w.u8(l.maxCadencePercent)
            w.u8(l.maxSpeedPercent)
            w.u8((l.torqueAmplificationFactor * 10).roundToInt())
        }
        return w.toByteArray()
    }

    @Throws(ValidationException::class)
    fun validate() {
        limits(maxCurrentAmps, 5, maxCurrentLimitAmps, "Max Current (A)")
        limits(currentRampAmpsSecond, 1, 255, "Current Ramp (A/s)")
        limits(maxBatteryVolts, 1, 100, "Max Battery Voltage (V)")
        limits(lowCutoffVolts, 1, 100, "Low Voltage Cutoff (V)")
        if (lowCutoffVolts >= maxBatteryVolts) {
            throw ValidationException("Low Voltage Cutoff (V) must be lower than Max Battery Voltage (V).")
        }

        limits(wheelSizeInch, 10, 40, "Wheel Size (inch)")
        limits(numWheelSensorSignals, 1, 10, "Wheel Sensor Signals")
        limits(maxSpeedKph, 0, 180, "Max Speed (km/h)")
        limits(pretensionSpeedCutoffKph, 0, 100, "Pretension Speed Cutoff (km/h)")
        limits(pretensionCurrentPercent, 1, PRETENSION_CURRENT_LIMIT_PERCENT, "Pretension Current (%)")

        limits(pasStartDelayPulses, 0, 24, "Pas Delay (pulses)")
        limits(pasStopDelayMilliseconds, 50, 1000, "Pas Stop Delay (ms)")
        limits(pasKeepCurrentPercent, 10, 100, "Pas Keep Current (%)")
        limits(pasKeepCurrentCadenceRpm, 0, 255, "Pas Keep Current Cadence (rpm)")

        limits(throttleStartMillivolts, 200, 2500, "Throttle Start (mV)")
        limits(throttleEndMillivolts, 2500, THROTTLE_END_LIMIT_MV, "Throttle End (mV)")
        if (throttleEndMillivolts < throttleStartMillivolts + THROTTLE_MIN_RANGE_MV) {
            throw ValidationException("Throttle End (mV) must be at least $THROTTLE_MIN_RANGE_MV mV higher than Throttle Start (mV).")
        }
        limits(throttleStartPercent, 0, 100, "Throttle Start (%)")
        limits(throttleGlobalSpeedLimitPercent, 0, 100, "Throttle Global Speed Limit (%)")

        limits(shiftInterruptDuration, 50, 2000, "Shift Interrupt Duration (ms)")
        limits(shiftInterruptCurrentThresholdPercent, 0, 100, "Shift Interrupt Current Threshold (%)")
        limits(shiftSensorDebounceMilliseconds, 1, 25, "Shift Sensor Filter Time (ms)")

        limits(assistStartupLevel, 0, 9, "Assist Startup Level")

        for ((name, levels) in listOf("Standard" to standardAssistLevels, "Sport" to sportAssistLevels)) {
            if (levels.size != NUM_LEVELS) throw ValidationException("$name: expected $NUM_LEVELS assist levels.")
            levels.forEachIndexed { i, l ->
                limits(l.maxCurrentPercent, 0, 100, "$name (Level $i): Target Power (%)")
                limits(l.maxThrottlePercent, 0, 100, "$name (Level $i): Max Throttle (%)")
                limits(l.maxCadencePercent, 0, 100, "$name (Level $i): Max Cadence (%)")
                limits(l.maxSpeedPercent, 0, 100, "$name (Level $i): Max Speed (%)")
                limits(l.torqueAmplificationFactor, 0, 25, "$name (Level $i): Torque Amplification")
                if ((l.type and AssistFlags.PAS_TORQUE) != 0) {
                    throw ValidationException("$name (Level $i): Torque PAS is not supported, select another assist type.")
                }
            }
        }
    }

    private fun limits(value: Int, min: Int, max: Int, name: String) {
        if (value < min || value > max) throw ValidationException("$name must be in interval $min-$max.")
    }

    private fun limits(value: Float, min: Int, max: Int, name: String) {
        if (value.isNaN() || value < min || value > max) throw ValidationException("$name must be in interval $min-$max.")
    }

    private class Writer {
        private val out = java.io.ByteArrayOutputStream()
        fun u8(v: Int) = out.write(v and 0xff)
        fun bool(v: Boolean) = out.write(if (v) 1 else 0)
        fun u16(v: Int) { out.write(v and 0xff); out.write((v shr 8) and 0xff) }
        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private class Reader(private val buf: ByteArray) {
        private var pos = 0
        fun u8(): Int = buf[pos++].toInt() and 0xff
        fun bool(): Boolean = u8() != 0
        fun u16(): Int { val lo = u8(); return lo or (u8() shl 8) }
    }

    companion object {
        const val CURRENT_VERSION = 8
        const val MIN_VERSION = 1
        const val MAX_VERSION = CURRENT_VERSION

        // First config version defined by OpenBBS. Versions below are shared with upstream bbs-fw
        // and can be read from controllers running it, e.g. to migrate settings.
        const val OPENBBS_MIN_VERSION = 6

        const val NUM_LEVELS = 10

        const val DEFAULT_SHIFT_SENSOR_DEBOUNCE_MS = 10
        const val DEFAULT_PRETENSION_CURRENT_PERCENT = 3
        const val PRETENSION_CURRENT_LIMIT_PERCENT = 10

        // Must match limits in firmware (fwconfig.h), configuration outside limits is rejected by firmware.
        const val THROTTLE_END_LIMIT_MV = 4500
        const val THROTTLE_MIN_RANGE_MV = 500

        fun byteSize(version: Int): Int = when (version) {
            1 -> 120
            2 -> 124
            3 -> 149
            4 -> 152
            5 -> 154
            6 -> 155
            7 -> 156
            8 -> 157
            else -> 0
        }

        /** Parse configuration of any supported version as stored by the firmware, null if size does not match. */
        fun parse(version: Int, buffer: ByteArray, target: Controller = Controller.Unknown): Configuration? {
            if (version < MIN_VERSION || version > MAX_VERSION || buffer.size != byteSize(version)) return null
            val r = Reader(buffer)

            val useFreedomUnits = r.bool()

            val maxCurrentAmps = r.u8()
            val currentRampAmpsSecond = r.u8()
            val maxBatteryVolts = if (version >= 2) r.u16() / 100f else 0f
            val lowCutoffVolts = r.u8()
            val maxSpeedKph = r.u8()

            val useSpeedSensor = r.bool()
            // was "use display" before version 3
            val shiftOrDisplay = r.bool()
            val useShiftSensor = if (version >= 3) shiftOrDisplay else true
            val usePushWalk = r.bool()
            val useTemperatureSensor = if (version >= 2) TemperatureSensor.fromId(r.u8()) else TemperatureSensor.All
            val lightsMode = if (version >= 4) LightsMode.fromId(r.u8()) else LightsMode.Default
            val usePretension = if (version >= 5) r.bool() else false
            val pretensionSpeedCutoffKph = if (version >= 5) r.u8() else 0
            val pretensionCurrentPercent = if (version >= 7) r.u8() else DEFAULT_PRETENSION_CURRENT_PERCENT
            val pretensionMode = if (version >= 8) PretensionMode.fromId(r.u8()) else PretensionMode.Coast

            val wheelSizeInch = r.u16() / 10f
            val numWheelSensorSignals = r.u8()

            val pasStartDelayPulses = r.u8()
            val pasStopDelayMilliseconds = r.u8() * 10
            val pasKeepCurrentPercent = if (version >= 3) r.u8() else 100
            val pasKeepCurrentCadenceRpm = if (version >= 3) r.u8() else 255

            val throttleStartMillivolts = r.u16()
            val throttleEndMillivolts = r.u16()
            val throttleStartPercent = r.u8()
            val throttleGlobalSpeedLimit = if (version >= 4) ThrottleGlobalSpeedLimit.fromId(r.u8()) else ThrottleGlobalSpeedLimit.Disabled
            val throttleGlobalSpeedLimitPercent = if (version >= 4) r.u8() else 100

            val shiftInterruptDuration = if (version >= 3) r.u16() else 600
            val shiftInterruptCurrentThresholdPercent = if (version >= 3) r.u8() else 10
            val shiftSensorDebounceMilliseconds = if (version >= 6) r.u8() else DEFAULT_SHIFT_SENSOR_DEBOUNCE_MS

            val walkModeDataDisplay = if (version >= 2) WalkModeData.fromId(r.u8()) else WalkModeData.Speed

            val assistModeSelection = AssistModeSelect.fromId(r.u8())
            val assistStartupLevel = r.u8()

            fun levels() = List(NUM_LEVELS) {
                AssistLevel(
                    type = r.u8(),
                    maxCurrentPercent = r.u8(),
                    maxThrottlePercent = r.u8(),
                    maxCadencePercent = r.u8(),
                    maxSpeedPercent = r.u8(),
                    torqueAmplificationFactor = if (version >= 3) r.u8() / 10f else 0f
                )
            }
            val standard = levels()
            val sport = levels()

            return Configuration(
                target, useFreedomUnits, maxCurrentAmps, currentRampAmpsSecond, maxBatteryVolts, lowCutoffVolts, maxSpeedKph,
                useSpeedSensor, useShiftSensor, usePushWalk, usePretension, pretensionSpeedCutoffKph, pretensionCurrentPercent,
                pretensionMode,
                useTemperatureSensor, lightsMode, wheelSizeInch, numWheelSensorSignals,
                pasStartDelayPulses, pasStopDelayMilliseconds, pasKeepCurrentPercent, pasKeepCurrentCadenceRpm,
                throttleStartMillivolts, throttleEndMillivolts, throttleStartPercent, throttleGlobalSpeedLimit, throttleGlobalSpeedLimitPercent,
                shiftInterruptDuration, shiftInterruptCurrentThresholdPercent, shiftSensorDebounceMilliseconds,
                walkModeDataDisplay, assistModeSelection, assistStartupLevel, standard, sport
            )
        }
    }
}

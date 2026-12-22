/*
 * OpenBBS Tool for Android
 *
 * Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */
package io.github.ajanecek.openbbs.core

import org.w3c.dom.Element
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Configuration files in the same XML format as the Windows tool, files can be exchanged between the two. */
object ConfigXml {
    private const val NAMESPACE = "https://github.com/danielnilsson9/bbs-fw"

    private fun fmt(f: Float): String {
        val s = f.toString()
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }

    private fun flagsToString(type: Int): String {
        val names = AssistFlags.names.filter { (type and it.first) != 0 }.map { it.second }
        return if (names.isEmpty()) "None" else names.joinToString(" ")
    }

    private fun flagsFromString(s: String): Int {
        var result = 0
        for (name in s.trim().split(Regex("[\\s,]+"))) {
            if (name.isEmpty() || name == "None") continue
            val flag = AssistFlags.names.firstOrNull { it.second == name }
                ?: throw IllegalArgumentException("Unknown assist type '$name' in configuration file.")
            result = result or flag.first
        }
        return result
    }

    fun write(c: Configuration): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        sb.append("<BBSFW xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xmlns:xsd=\"http://www.w3.org/2001/XMLSchema\" xmlns=\"$NAMESPACE\">\n")
        fun el(name: String, value: Any) = sb.append("  <$name>$value</$name>\n")
        el("MaxCurrentAmps", c.maxCurrentAmps)
        el("CurrentRampAmpsSecond", c.currentRampAmpsSecond)
        el("MaxBatteryVolts", fmt(c.maxBatteryVolts))
        el("LowCutoffVolts", c.lowCutoffVolts)
        el("MaxSpeedKph", c.maxSpeedKph)
        el("UseSpeedSensor", c.useSpeedSensor)
        el("UseShiftSensor", c.useShiftSensor)
        el("UsePushWalk", c.usePushWalk)
        el("UsePretension", c.usePretension)
        el("PretensionSpeedCutoffKph", c.pretensionSpeedCutoffKph)
        el("PretensionCurrentPercent", c.pretensionCurrentPercent)
        el("PretensionMode", c.pretensionMode.name)
        el("UseTemperatureSensor", c.useTemperatureSensor.name)
        el("LightsMode", c.lightsMode.name)
        el("WheelSizeInch", fmt(c.wheelSizeInch))
        el("NumWheelSensorSignals", c.numWheelSensorSignals)
        el("PasStartDelayPulses", c.pasStartDelayPulses)
        el("PasStopDelayMilliseconds", c.pasStopDelayMilliseconds)
        el("PasKeepCurrentPercent", c.pasKeepCurrentPercent)
        el("PasKeepCurrentCadenceRpm", c.pasKeepCurrentCadenceRpm)
        el("ThrottleStartMillivolts", c.throttleStartMillivolts)
        el("ThrottleEndMillivolts", c.throttleEndMillivolts)
        el("ThrottleStartPercent", c.throttleStartPercent)
        el("ThrottleGlobalSpeedLimit", c.throttleGlobalSpeedLimit.name)
        el("ThrottleGlobalSpeedLimitPercent", c.throttleGlobalSpeedLimitPercent)
        el("ShiftInterruptDuration", c.shiftInterruptDuration)
        el("ShiftInterruptCurrentThresholdPercent", c.shiftInterruptCurrentThresholdPercent)
        el("ShiftSensorDebounceMilliseconds", c.shiftSensorDebounceMilliseconds)
        el("WalkModeDataDisplay", c.walkModeDataDisplay.name)
        el("AssistModeSelection", c.assistModeSelection.name)
        el("AssistStartupLevel", c.assistStartupLevel)
        for ((name, levels) in listOf("StandardAssistLevels" to c.standardAssistLevels, "SportAssistLevels" to c.sportAssistLevels)) {
            sb.append("  <$name>\n")
            for (l in levels) {
                sb.append("    <AssistLevel Type=\"${flagsToString(l.type)}\" MaxCurrentPercent=\"${l.maxCurrentPercent}\"")
                sb.append(" MaxThrottlePercent=\"${l.maxThrottlePercent}\" MaxCadencePercent=\"${l.maxCadencePercent}\"")
                sb.append(" MaxSpeedPercent=\"${l.maxSpeedPercent}\" TorqueAmplificationFactor=\"${fmt(l.torqueAmplificationFactor)}\" />\n")
            }
            sb.append("  </$name>\n")
        }
        el("Controller", c.target.name)
        sb.append("</BBSFW>")
        return sb.toString()
    }

    /** Settings missing in the file (older versions) get their default value. Throws on a file which is not a configuration. */
    fun read(input: InputStream): Configuration {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        } catch (_: Exception) {
            // not supported by all parsers
        }
        val root = factory.newDocumentBuilder().parse(input).documentElement
        if (root == null || root.tagName != "BBSFW") {
            throw IllegalArgumentException("Not an OpenBBS / bbs-fw configuration file.")
        }

        val values = HashMap<String, String>()
        val lists = HashMap<String, List<AssistLevel>>()
        var node = root.firstChild
        while (node != null) {
            if (node is Element) {
                if (node.tagName == "StandardAssistLevels" || node.tagName == "SportAssistLevels") {
                    lists[node.tagName] = readLevels(node)
                } else {
                    values[node.tagName] = node.textContent.trim()
                }
            }
            node = node.nextSibling
        }

        fun int(name: String, default: Int) = values[name]?.let { v ->
            v.toIntOrNull() ?: throw IllegalArgumentException("Invalid value '$v' for $name in configuration file.")
        } ?: default
        fun float(name: String, default: Float) = values[name]?.let { v ->
            v.toFloatOrNull() ?: throw IllegalArgumentException("Invalid value '$v' for $name in configuration file.")
        } ?: default
        fun bool(name: String, default: Boolean) = values[name]?.let { it.equals("true", true) || it == "1" } ?: default
        fun <T : Enum<T>> enum(name: String, all: List<T>, default: T): T = values[name]?.let { v ->
            all.firstOrNull { it.name == v } ?: throw IllegalArgumentException("Invalid value '$v' for $name in configuration file.")
        } ?: default

        val d = Configuration()
        return Configuration(
            target = Controller.fromName(values["Controller"] ?: ""),
            maxCurrentAmps = int("MaxCurrentAmps", d.maxCurrentAmps),
            currentRampAmpsSecond = int("CurrentRampAmpsSecond", d.currentRampAmpsSecond),
            maxBatteryVolts = float("MaxBatteryVolts", d.maxBatteryVolts),
            lowCutoffVolts = int("LowCutoffVolts", d.lowCutoffVolts),
            maxSpeedKph = int("MaxSpeedKph", d.maxSpeedKph),
            useSpeedSensor = bool("UseSpeedSensor", d.useSpeedSensor),
            useShiftSensor = bool("UseShiftSensor", d.useShiftSensor),
            usePushWalk = bool("UsePushWalk", d.usePushWalk),
            usePretension = bool("UsePretension", d.usePretension),
            pretensionSpeedCutoffKph = int("PretensionSpeedCutoffKph", d.pretensionSpeedCutoffKph),
            pretensionCurrentPercent = int("PretensionCurrentPercent", d.pretensionCurrentPercent),
            pretensionMode = enum("PretensionMode", PretensionMode.entries, d.pretensionMode),
            useTemperatureSensor = enum("UseTemperatureSensor", TemperatureSensor.entries, d.useTemperatureSensor),
            lightsMode = enum("LightsMode", LightsMode.entries, d.lightsMode),
            wheelSizeInch = float("WheelSizeInch", d.wheelSizeInch),
            numWheelSensorSignals = int("NumWheelSensorSignals", d.numWheelSensorSignals),
            pasStartDelayPulses = int("PasStartDelayPulses", d.pasStartDelayPulses),
            pasStopDelayMilliseconds = int("PasStopDelayMilliseconds", d.pasStopDelayMilliseconds),
            pasKeepCurrentPercent = int("PasKeepCurrentPercent", d.pasKeepCurrentPercent),
            pasKeepCurrentCadenceRpm = int("PasKeepCurrentCadenceRpm", d.pasKeepCurrentCadenceRpm),
            throttleStartMillivolts = int("ThrottleStartMillivolts", d.throttleStartMillivolts),
            throttleEndMillivolts = int("ThrottleEndMillivolts", d.throttleEndMillivolts),
            throttleStartPercent = int("ThrottleStartPercent", d.throttleStartPercent),
            throttleGlobalSpeedLimit = enum("ThrottleGlobalSpeedLimit", ThrottleGlobalSpeedLimit.entries, d.throttleGlobalSpeedLimit),
            throttleGlobalSpeedLimitPercent = int("ThrottleGlobalSpeedLimitPercent", d.throttleGlobalSpeedLimitPercent),
            shiftInterruptDuration = int("ShiftInterruptDuration", d.shiftInterruptDuration),
            shiftInterruptCurrentThresholdPercent = int("ShiftInterruptCurrentThresholdPercent", d.shiftInterruptCurrentThresholdPercent),
            shiftSensorDebounceMilliseconds = int("ShiftSensorDebounceMilliseconds", d.shiftSensorDebounceMilliseconds),
            walkModeDataDisplay = enum("WalkModeDataDisplay", WalkModeData.entries, d.walkModeDataDisplay),
            assistModeSelection = enum("AssistModeSelection", AssistModeSelect.entries, d.assistModeSelection),
            assistStartupLevel = int("AssistStartupLevel", d.assistStartupLevel),
            standardAssistLevels = lists["StandardAssistLevels"] ?: d.standardAssistLevels,
            sportAssistLevels = lists["SportAssistLevels"] ?: d.sportAssistLevels
        )
    }

    private fun readLevels(parent: Element): List<AssistLevel> {
        val result = ArrayList<AssistLevel>()
        var node = parent.firstChild
        while (node != null) {
            if (node is Element && node.tagName == "AssistLevel") {
                val e: Element = node
                fun int(name: String): Int {
                    val v = e.getAttribute(name)
                    if (v.isEmpty()) return 0
                    return v.toIntOrNull() ?: throw IllegalArgumentException("Invalid value '$v' for $name in configuration file.")
                }
                val torque = e.getAttribute("TorqueAmplificationFactor")
                result.add(
                    AssistLevel(
                        type = flagsFromString(e.getAttribute("Type")),
                        maxCurrentPercent = int("MaxCurrentPercent"),
                        maxThrottlePercent = int("MaxThrottlePercent"),
                        maxCadencePercent = int("MaxCadencePercent"),
                        maxSpeedPercent = int("MaxSpeedPercent"),
                        torqueAmplificationFactor = if (torque.isEmpty()) 0f else torque.toFloatOrNull()
                            ?: throw IllegalArgumentException("Invalid value '$torque' for TorqueAmplificationFactor in configuration file.")
                    )
                )
            }
            node = node.nextSibling
        }
        // Always exactly ten levels, as in the firmware.
        while (result.size < Configuration.NUM_LEVELS) result.add(AssistLevel())
        return result.take(Configuration.NUM_LEVELS)
    }
}

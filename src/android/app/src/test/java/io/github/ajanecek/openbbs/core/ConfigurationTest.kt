package io.github.ajanecek.openbbs.core

import org.junit.Assert.*
import org.junit.Test

/**
 * cfg.bin, cfg.xml and old.xml in test resources were produced by the Windows tool's own model code
 * from the sample configuration below. The binary layout was in turn checked against the firmware's config_t.
 * The tests of the Windows tool (src/tool-tests) use the same files and the same sample configuration,
 * change both when the configuration layout or file format changes.
 */
class ConfigurationTest {
    private fun res(name: String) = javaClass.classLoader!!.getResourceAsStream(name)!!

    private fun sample(target: Controller = Controller.BBS02) = Configuration(
        target = target, useFreedomUnits = true,
        maxCurrentAmps = 25, currentRampAmpsSecond = 11, maxBatteryVolts = 54.6f, lowCutoffVolts = 42, maxSpeedKph = 99,
        useSpeedSensor = true, useShiftSensor = true, usePushWalk = false, usePretension = true,
        pretensionSpeedCutoffKph = 17, pretensionCurrentPercent = 4, pretensionMode = PretensionMode.Backpedal,
        useTemperatureSensor = TemperatureSensor.Controller, lightsMode = LightsMode.AlwaysOn,
        wheelSizeInch = 27.5f, numWheelSensorSignals = 6,
        pasStartDelayPulses = 5, pasStopDelayMilliseconds = 200, pasKeepCurrentPercent = 60, pasKeepCurrentCadenceRpm = 41,
        throttleStartMillivolts = 1000, throttleEndMillivolts = 3600, throttleStartPercent = 2,
        throttleGlobalSpeedLimit = ThrottleGlobalSpeedLimit.Enabled, throttleGlobalSpeedLimitPercent = 77,
        shiftInterruptDuration = 600, shiftInterruptCurrentThresholdPercent = 12, shiftSensorDebounceMilliseconds = 14,
        walkModeDataDisplay = WalkModeData.BatteryPercent,
        assistModeSelection = AssistModeSelect.Lights, assistStartupLevel = 4,
        standardAssistLevels = List(10) { AssistLevel(AssistFlags.PAS or AssistFlags.THROTTLE, 10 + it, 20 + it, 30 + it, 40 + it, 0f) },
        sportAssistLevels = List(10) { AssistLevel(AssistFlags.THROTTLE, 50 + it, 60 + it, 70 + it, 80 + it, 0f) }
    )

    private fun rejected(c: Configuration): String? = try { c.validate(); null } catch (e: ValidationException) { e.message }

    @Test fun bufferIsIdenticalToWindowsTool() {
        val expected = res("cfg.bin").readBytes()
        assertEquals(157, expected.size)
        assertArrayEquals(expected, sample().toBuffer())
    }

    @Test fun parsesWindowsToolBuffer() {
        val parsed = Configuration.parse(8, res("cfg.bin").readBytes(), Controller.BBS02)
        assertEquals(sample(), parsed)
        assertEquals(4, res("cfg.bin").readBytes()[14].toInt())  // pretension current percent
        assertEquals(1, res("cfg.bin").readBytes()[15].toInt())  // pretension mode
        assertEquals(14, res("cfg.bin").readBytes()[33].toInt()) // shift sensor debounce
    }

    @Test fun parsesOlderVersions() {
        val coast = sample(Controller.Unknown).copy(pretensionMode = PretensionMode.Coast)
        val v8 = res("cfg.bin").readBytes().toMutableList()
        val v7 = v8.toMutableList().also { it.removeAt(15) }
        val c7 = Configuration.parse(7, v7.toByteArray())!!
        assertEquals(156, v7.size)
        assertEquals(PretensionMode.Coast, c7.pretensionMode)
        assertEquals(coast, c7)

        val v6 = v7.toMutableList().also { it.removeAt(14) }
        val c6 = Configuration.parse(6, v6.toByteArray())!!
        assertEquals(3, c6.pretensionCurrentPercent)
        assertEquals(14, c6.shiftSensorDebounceMilliseconds)
        assertEquals(17, c6.pretensionSpeedCutoffKph)
        assertEquals(4, c6.assistStartupLevel)
        assertEquals(coast.copy(pretensionCurrentPercent = 3), c6)

        val v5 = v6.toMutableList().also { it.removeAt(31) }
        val c5 = Configuration.parse(5, v5.toByteArray())!!
        assertEquals(10, c5.shiftSensorDebounceMilliseconds)
        assertEquals(coast.copy(pretensionCurrentPercent = 3, shiftSensorDebounceMilliseconds = 10), c5)

        // bbs-fw 1.5.0, no pretension
        val v4 = v5.toMutableList().also { it.removeAt(13); it.removeAt(12) }
        val c4 = Configuration.parse(4, v4.toByteArray())!!
        assertEquals(152, v4.size)
        assertFalse(c4.usePretension)
        assertEquals(0, c4.pretensionSpeedCutoffKph)
        assertEquals(27.5f, c4.wheelSizeInch)
        assertEquals(coast.copy(pretensionCurrentPercent = 3, shiftSensorDebounceMilliseconds = 10,
            usePretension = false, pretensionSpeedCutoffKph = 0), c4)

        assertNull(Configuration.parse(7, v6.toByteArray()))
        assertNull(Configuration.parse(8, v7.toByteArray()))
        assertNull(Configuration.parse(9, v8.toByteArray()))
        for (v in 1..8) assertNotNull(Configuration.parse(v, ByteArray(Configuration.byteSize(v))))
    }

    @Test fun readsWindowsToolFile() {
        val c = ConfigXml.read(res("cfg.xml"))
        assertEquals(sample().copy(useFreedomUnits = false), c)
    }

    @Test fun readsOldFileWithDefaults() {
        val c = ConfigXml.read(res("old.xml"))
        assertEquals(Controller.Unknown, c.target)
        assertEquals(10, c.shiftSensorDebounceMilliseconds)
        assertEquals(3, c.pretensionCurrentPercent)
        assertEquals(PretensionMode.Coast, c.pretensionMode)
        // connected controller type is kept when a file without controller type is opened
        val merged = Configuration(target = Controller.BBS02).updatedFrom(c)
        assertEquals(Controller.BBS02, merged.target)
        assertEquals(30, merged.maxCurrentLimitAmps)
        assertEquals(25, merged.maxCurrentAmps)
    }

    @Test fun fileRoundTripAndFormat() {
        val text = ConfigXml.write(sample())
        assertEquals(sample().copy(useFreedomUnits = false), ConfigXml.read(text.byteInputStream()))
        val expected = res("cfg.xml").readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF").replace("\r\n", "\n").trim()
        assertEquals(expected, text.trim())

        val torque = sample().let { s ->
            s.copy(standardAssistLevels = s.standardAssistLevels.map { it.copy(type = AssistFlags.PAS or AssistFlags.PAS_TORQUE, torqueAmplificationFactor = 2.5f) },
                sportAssistLevels = s.sportAssistLevels.map { it.copy(type = 0) })
        }
        val t2 = ConfigXml.write(torque)
        assertTrue(t2.contains("Type=\"Pas PasTorque\"") && t2.contains("Type=\"None\"") && t2.contains("TorqueAmplificationFactor=\"2.5\""))
        assertEquals(torque.copy(useFreedomUnits = false), ConfigXml.read(t2.byteInputStream()))
    }

    @Test fun rejectsGarbageFile() {
        assertThrows(Exception::class.java) { ConfigXml.read("hello".byteInputStream()) }
        assertThrows(Exception::class.java) { ConfigXml.read("<Other/>".byteInputStream()) }
        assertThrows(Exception::class.java) { ConfigXml.read("<BBSFW><MaxCurrentAmps>abc</MaxCurrentAmps></BBSFW>".byteInputStream()) }
    }

    @Test fun validation() {
        assertNull(rejected(sample()))
        assertNotNull(rejected(sample().copy(maxCurrentAmps = 45)))
        assertNull(rejected(sample().copy(maxCurrentAmps = 30)))
        assertNotNull(rejected(sample().copy(maxCurrentAmps = 31)))
        assertNull(rejected(sample(Controller.BBSHD).copy(maxCurrentAmps = 33)))
        assertNotNull(rejected(sample().copy(throttleEndMillivolts = 5000)))
        assertNotNull(rejected(sample().copy(throttleStartMillivolts = 2500, throttleEndMillivolts = 2500)))
        assertNotNull(rejected(sample().copy(maxBatteryVolts = 41f)))
        assertNotNull(rejected(sample().copy(shiftSensorDebounceMilliseconds = 0)))
        assertNotNull(rejected(sample().copy(pretensionCurrentPercent = 11)))
        assertNotNull(rejected(sample().copy(wheelSizeInch = Float.NaN)))
        val torque = sample().let { s -> s.copy(standardAssistLevels = s.standardAssistLevels.mapIndexed { i, l -> if (i == 2) l.copy(type = l.type or AssistFlags.PAS_TORQUE) else l }) }
        assertTrue(rejected(torque)!!.contains("Standard (Level 2)"))
        assertNotNull(rejected(torque.copy(target = Controller.Unknown)))
        val fixed = torque.standardAssistLevels[2].withPasVariant(AssistPasVariant.Cadence)
        assertEquals(0, fixed.type and AssistFlags.PAS_TORQUE)
        assertEquals(Controller.Unknown, Controller.fromId(3))
    }

    @Test fun temperatureSensorFollowsController() {
        val all = sample(Controller.Unknown).copy(useTemperatureSensor = TemperatureSensor.All)
        assertEquals(TemperatureSensor.Controller, all.withTarget(Controller.BBS02).useTemperatureSensor)
        assertEquals(TemperatureSensor.All, all.withTarget(Controller.BBSHD).useTemperatureSensor)
        assertEquals(TemperatureSensor.Disabled, all.copy(useTemperatureSensor = TemperatureSensor.Motor).withTarget(Controller.BBS02).useTemperatureSensor)
        assertEquals(listOf(TemperatureSensor.Disabled, TemperatureSensor.Controller), all.withTarget(Controller.BBS02).temperatureSensorOptions)
        assertEquals(all, all.withTarget(Controller.Unknown))
    }

    @Test fun assistLevelTypeChanges() {
        val pas = AssistLevel(AssistFlags.PAS or AssistFlags.THROTTLE or AssistFlags.CADENCE_OVERRIDE, 50, 60, 70, 80, 0f)
        assertEquals(AssistBaseType.Pas, pas.baseType)
        assertTrue(pas.isThrottleEnabled)

        val thr = pas.withBaseType(AssistBaseType.Throttle)
        assertEquals(AssistFlags.THROTTLE, thr.type)
        assertEquals(0, thr.maxCurrentPercent)
        assertEquals(60, thr.maxThrottlePercent)

        val off = pas.withBaseType(AssistBaseType.Disabled)
        assertEquals(AssistLevel(0, 0, 0, 70, 0, 0f), off)

        val back = thr.withBaseType(AssistBaseType.Pas)
        assertEquals(AssistFlags.PAS, back.type)
        assertEquals(0, back.maxThrottlePercent)

        val variable = pas.withPasVariant(AssistPasVariant.Variable)
        assertEquals(AssistFlags.PAS or AssistFlags.PAS_VARIABLE, variable.type)
        assertEquals(0, variable.maxThrottlePercent)
        assertEquals(AssistPasVariant.Variable, variable.pasVariant)
        assertEquals(AssistFlags.PAS, variable.withPasVariant(AssistPasVariant.Cadence).type)

        assertEquals(AssistBaseType.Cruise, AssistLevel().withBaseType(AssistBaseType.Cruise).baseType)
        assertEquals(pas.type and AssistFlags.THROTTLE.inv(), pas.withThrottleEnabled(false).type)
    }
}

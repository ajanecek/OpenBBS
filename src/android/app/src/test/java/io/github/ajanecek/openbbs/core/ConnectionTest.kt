package io.github.ajanecek.openbbs.core

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** Controller side of the protocol, written from the firmware's extcom.c. */
private class FakeController(
    var major: Int = 1, var minor: Int = 2, var patch: Int = 0,
    var configVersion: Int = 8, var typeByte: Int = 2 or 0x80,
    var config: ByteArray = ByteArray(157),
    var accept: Boolean = true,
    var poweredOn: Boolean = true,
    var chunk: Int = 1000
) {
    lateinit var toTool: (ByteArray) -> Unit
    val received = ArrayList<ByteArray>()
    var eventLogEnabled: Boolean? = null
    var calibration: Int? = null
    private val buf = ArrayList<Byte>()

    private fun reply(vararg body: Int) {
        val b = body.map { it.toByte() }.toByteArray()
        val sum = b.sumOf { it.toInt() and 0xff } and 0xff
        val msg = b + sum.toByte()
        msg.toList().chunked(chunk).forEach { toTool(it.toByteArray()) }
    }

    fun fromTool(data: ByteArray) {
        if (!poweredOn) return
        received.add(data)
        buf.addAll(data.toList())
        fun at(i: Int) = buf[i].toInt() and 0xff
        fun sumOk(n: Int) = (0 until n).sumOf { at(it) } and 0xff == at(n)
        while (buf.size >= 3) {
            val used: Int
            if (at(0) == 0x01 && at(1) == 0x01) {
                assertTrue(sumOk(2)); used = 3
                reply(0x01, 0x01, major, minor, patch, configVersion, typeByte)
            } else if (at(0) == 0x01 && at(1) == 0x03) {
                assertTrue(sumOk(2)); used = 3
                reply(0x01, 0x03, configVersion, config.size, *config.map { it.toInt() and 0xff }.toIntArray())
            } else if (at(0) == 0x02 && at(1) == 0xf0) {
                if (buf.size < 4) return
                assertTrue(sumOk(3)); used = 4
                eventLogEnabled = at(2) != 0
                reply(0x02, 0xf0, at(2))
            } else if (at(0) == 0x02 && at(1) == 0xf1) {
                if (buf.size < 4 || buf.size < 4 + at(3) + 1) return
                val len = at(3)
                assertTrue(sumOk(4 + len)); used = 4 + len + 1
                val ok = accept && at(2) == configVersion && len == config.size
                if (ok) config = ByteArray(len) { buf[4 + it] }
                reply(0x02, 0xf1, if (ok) 1 else 0)
            } else if (at(0) == 0x02 && at(1) == 0xf2) {
                assertTrue(sumOk(2)); used = 3
                config = ByteArray(config.size)
                reply(0x02, 0xf2, 1)
            } else if (at(0) == 0x02 && at(1) == 0xf3) {
                if (buf.size < 5) return
                assertTrue(sumOk(4)); used = 5
                calibration = (at(2) shl 8) or at(3)
                reply(0x02, 0xf3, at(2), at(3))
            } else {
                fail("unexpected request"); return
            }
            repeat(used) { buf.removeAt(0) }
        }
    }
}

class ConnectionTest {
    private val sampleBuffer get() = javaClass.classLoader!!.getResourceAsStream("cfg.bin")!!.readBytes()

    private fun pair(ctrl: FakeController): BbsConnection {
        lateinit var conn: BbsConnection
        conn = BbsConnection({ ctrl.fromTool(it) })
        ctrl.toTool = { conn.onBytes(it) }
        return conn
    }

    @Test fun connectReadWriteReset() = runTest {
        val ctrl = FakeController(config = sampleBuffer)
        val conn = pair(ctrl)
        assertTrue(conn.connect(5000))
        assertEquals(Controller.BBS02, conn.controller)
        assertTrue(conn.isOpenBbs)
        assertEquals("OpenBBS 1.2.0", conn.firmwareVersion)
        assertEquals(8, conn.configVersion)
        assertEquals(true, ctrl.eventLogEnabled)

        val cfg = conn.readConfiguration(5000)!!
        assertEquals(Controller.BBS02, cfg.target)
        assertEquals(25, cfg.maxCurrentAmps)
        assertEquals(27.5f, cfg.wheelSizeInch)
        assertEquals(4, cfg.pretensionCurrentPercent)
        assertEquals(PretensionMode.Backpedal, cfg.pretensionMode)

        val changed = cfg.copy(maxCurrentAmps = 18, pretensionCurrentPercent = 5)
        assertEquals(true, conn.writeConfiguration(changed, 5000))
        assertArrayEquals(changed.toBuffer(), ctrl.config)
        assertEquals(changed, conn.readConfiguration(5000))

        ctrl.accept = false
        assertEquals(false, conn.writeConfiguration(cfg, 5000))
        assertArrayEquals(changed.toBuffer(), ctrl.config)

        assertEquals(true, conn.resetConfiguration(5000))
        assertEquals(0, conn.readConfiguration(5000)!!.maxCurrentAmps)

        assertEquals(true, conn.calibrateBatteryVoltage(52.34f, 5000))
        assertEquals(5234, ctrl.calibration)

        conn.disconnect()
        assertEquals(false, ctrl.eventLogEnabled)
        assertFalse(conn.isConnected)
    }

    @Test fun responsesArrivingByteByByte() = runTest {
        val ctrl = FakeController(config = sampleBuffer, chunk = 1)
        val conn = pair(ctrl)
        assertTrue(conn.connect(5000))
        assertEquals(25, conn.readConfiguration(5000)!!.maxCurrentAmps)
    }

    @Test fun waitsForPowerOnAndTimesOut() = runTest {
        val ctrl = FakeController(poweredOn = false)
        val conn = pair(ctrl)
        val job = async { conn.connect(10000) }
        launch { delay(3000); ctrl.poweredOn = true }
        assertTrue(job.await())

        val dead = FakeController(poweredOn = false)
        val conn2 = pair(dead)
        assertFalse(conn2.connect(2000))
        assertFalse(conn2.isConnected)
        assertNull(conn2.readConfiguration(1000))
    }

    @Test fun upstreamFirmwareIsReadOnly() = runTest {
        // bbs-fw 1.5.0: config version 4, no OpenBBS flag
        val v4 = sampleBuffer.toMutableList().also { it.removeAt(33); it.removeAt(15); it.removeAt(14); it.removeAt(13); it.removeAt(12) }.toByteArray()
        val ctrl = FakeController(major = 1, minor = 5, patch = 0, configVersion = 4, typeByte = 2, config = v4)
        val conn = pair(ctrl)
        assertTrue(conn.connect(5000))
        assertFalse(conn.isOpenBbs)
        assertEquals("bbs-fw 1.5.0", conn.firmwareVersion)
        val cfg = conn.readConfiguration(5000)!!
        assertEquals(25, cfg.maxCurrentAmps)
        assertEquals(10, cfg.shiftSensorDebounceMilliseconds)
        assertThrows(IllegalStateException::class.java) { kotlinx.coroutines.runBlocking { conn.writeConfiguration(cfg, 100) } }
    }

    @Test fun firstBbsFwReleaseHasShortVersionMessage() = runTest {
        var conn: BbsConnection? = null
        conn = BbsConnection({ req ->
            if (req[1].toInt() == 0x01) conn!!.onBytes(byteArrayOf(0x01, 0x01, 1, 0, 0, 1, (0x01 + 0x01 + 1 + 0 + 0 + 1).toByte()))
        })
        assertTrue(conn.connect(2000))
        assertEquals(Controller.BBSHD, conn.controller)
        assertEquals("bbs-fw 1.0.0", conn.firmwareVersion)
    }

    @Test fun eventLogAndGarbage() {
        var t = 0L
        val events = ArrayList<EventLogEntry>()
        val conn = BbsConnection({ }, { t })
        conn.onEventLog = { events.add(it) }
        fun msg(vararg b: Int) = (b.toList() + (b.sum() and 0xff)).map { it.toByte() }.toByteArray()

        conn.onBytes(msg(0xee, 1))
        conn.onBytes(msg(0xed, 135, 0xff, 40))          // motor -1 C, controller 40 C
        conn.onBytes(msg(0xed, 128, 0, 55) + msg(0xee, 80))
        conn.onBytes(byteArrayOf(0x55, 0x66))            // garbage is dropped
        conn.onBytes(msg(0xed, 136, 0, 1))
        conn.onBytes(byteArrayOf(0xed.toByte(), 130.toByte()))  // partial message, then silence
        t += 2000
        conn.onBytes(msg(0xee, 77))
        conn.onBytes(byteArrayOf(0xee.toByte(), 1, 0))   // bad checksum

        assertEquals(listOf(
            "Motor initialization successful.",
            "Temperature, motor=-1C, controller=40C.",
            "Motor target current changed to 55%.",
            "Stored configuration contains invalid values, configuration reset to defaults.",
            "Thermal limiting activated, reducing power.",
            "Software reset by watchdog, software error."
        ), events.map { it.message })
        assertEquals(listOf(LogLevel.Info, LogLevel.Info, LogLevel.Info, LogLevel.Error, LogLevel.Warning, LogLevel.Error), events.map { it.level })
    }
}

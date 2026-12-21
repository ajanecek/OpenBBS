/*
 * OpenBBS Tool for Android
 *
 * Copyright (C) Alex Janecek, 2026.
 * Ported from the bbs-fw configuration tool, Copyright (C) Daniel Nilsson, 2022.
 *
 * Released under the GPL License, Version 3
 */
package io.github.ajanecek.openbbs.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Configuration protocol of the firmware, independent of how bytes are transported.
 * Bytes received from the controller are passed to [onBytes], [write] sends bytes to the controller
 * and may throw if the connection is lost.
 */
class BbsConnection(
    private val write: (ByteArray) -> Unit,
    private val now: () -> Long = System::currentTimeMillis
) {
    @Volatile var isConnected = false
        private set
    @Volatile var controller = Controller.Unknown
        private set
    /** True if connected controller runs OpenBBS firmware, false if it runs upstream bbs-fw. */
    @Volatile var isOpenBbs = false
        private set
    @Volatile var configVersion = 0
        private set
    @Volatile var firmwareVersion = ""
        private set

    @Volatile var onEventLog: ((EventLogEntry) -> Unit)? = null

    private val lock = Any()
    private val rx = ArrayList<Byte>()
    private var lastRecv = 0L

    @Volatile private var isConnecting = false
    @Volatile private var readConfig: CompletableDeferred<Configuration>? = null
    @Volatile private var writeConfig: CompletableDeferred<Boolean>? = null
    @Volatile private var resetConfig: CompletableDeferred<Boolean>? = null
    @Volatile private var voltageCalibration: CompletableDeferred<Boolean>? = null

    /** Ask for firmware version until the controller answers, it only answers once powered on. */
    suspend fun connect(timeoutMs: Long): Boolean {
        controller = Controller.Unknown
        isOpenBbs = false
        isConnected = false
        isConnecting = true
        try {
            withTimeoutOrNull(timeoutMs) {
                while (!isConnected) {
                    sendReadRequest(OPCODE_READ_FW_VERSION)
                    delay(200)
                }
            }
        } finally {
            isConnecting = false
        }
        if (isConnected) {
            sendEventLogEnable(true)
        }
        return isConnected
    }

    /** Stop the event log stream, the connection can not be used after this. */
    fun disconnect() {
        if (isConnected) {
            try {
                sendEventLogEnable(false)
            } catch (_: Exception) {
            }
        }
        isConnected = false
        isConnecting = false
    }

    /** Returns null on timeout. */
    suspend fun readConfiguration(timeoutMs: Long): Configuration? {
        val d = CompletableDeferred<Configuration>()
        readConfig = d
        sendReadRequest(OPCODE_READ_CONFIG)
        return withTimeoutOrNull(timeoutMs) { d.await() }
    }

    /** Returns null on timeout, false if rejected by the controller. */
    suspend fun writeConfiguration(config: Configuration, timeoutMs: Long): Boolean? {
        check(Configuration.CURRENT_VERSION == configVersion) { "Unsupported config version." }
        val cfg = config.toBuffer()
        val d = CompletableDeferred<Boolean>()
        writeConfig = d
        send(byteArrayOf(REQUEST_TYPE_WRITE.toByte(), OPCODE_WRITE_CONFIG.toByte(), Configuration.CURRENT_VERSION.toByte(), cfg.size.toByte()) + cfg)
        return withTimeoutOrNull(timeoutMs) { d.await() }
    }

    suspend fun resetConfiguration(timeoutMs: Long): Boolean? {
        val d = CompletableDeferred<Boolean>()
        resetConfig = d
        send(byteArrayOf(REQUEST_TYPE_WRITE.toByte(), OPCODE_WRITE_RESET_CONFIG.toByte()))
        return withTimeoutOrNull(timeoutMs) { d.await() }
    }

    /** Pass 0 volts to remove the stored calibration. */
    suspend fun calibrateBatteryVoltage(actualVolts: Float, timeoutMs: Long): Boolean? {
        val voltsX100 = (actualVolts * 100).toInt()
        val d = CompletableDeferred<Boolean>()
        voltageCalibration = d
        send(byteArrayOf(REQUEST_TYPE_WRITE.toByte(), OPCODE_WRITE_ADC_VOLTAGE_CALIBRATION.toByte(), (voltsX100 shr 8).toByte(), voltsX100.toByte()))
        return withTimeoutOrNull(timeoutMs) { d.await() }
    }

    fun onBytes(data: ByteArray) {
        synchronized(lock) {
            // check for communication error and reset
            val t = now()
            if (rx.isNotEmpty() && t - lastRecv > 1000) {
                rx.clear()
            }
            lastRecv = t
            for (b in data) rx.add(b)

            while (true) {
                val result = processMessage()
                if (result == DISCARD) {
                    rx.clear()
                } else if (result > 0) {
                    if (rx.size > result) rx.subList(0, result).clear() else rx.clear()
                } else {
                    break
                }
            }
        }
    }

    private fun at(i: Int) = rx[i].toInt() and 0xff

    private fun processMessage(): Int {
        if (rx.size < 1) return KEEP
        return when (at(0)) {
            RESPONSE_TYPE_READ -> processReadResponse()
            RESPONSE_TYPE_WRITE -> processWriteResponse()
            EVENT_LOG_ENTRY, EVENT_LOG_DATA_ENTRY -> processEventLogEntry()
            else -> DISCARD
        }
    }

    private fun processReadResponse(): Int {
        if (rx.size < 2) return KEEP
        return when (at(1)) {
            OPCODE_READ_FW_VERSION -> processFwVersion()
            OPCODE_READ_EVTLOG_ENABLE -> if (rx.size < 4) KEEP else 4
            OPCODE_READ_CONFIG -> processConfig()
            else -> DISCARD
        }
    }

    private fun processFwVersion(): Int {
        val sizeV1 = 7
        val sizeV2 = 8
        if (rx.size < sizeV1) return KEEP

        var size = sizeV1
        val major = at(2)
        val minor = at(3)
        val patch = at(4)

        // Controller model field was added in bbs-fw version 1.1, the first bbs-fw release (1.0, config version 1)
        // did not have it. OpenBBS always sends it but restarted version numbering at 1.0, tell them
        // apart on config version which is present in both layouts.
        if (major > 1 || minor > 0 || at(5) >= Configuration.OPENBBS_MIN_VERSION) {
            if (rx.size < sizeV2) return KEEP
            size = sizeV2
        }

        if (checksum(size - 1) == at(size - 1)) {
            configVersion = at(5)
            if (isConnecting && !isConnected) {
                val type = if (size == sizeV1) Controller.BBSHD.id else at(6)
                isOpenBbs = (type and OPENBBS_VARIANT_FLAG) != 0
                controller = Controller.fromId(type and OPENBBS_VARIANT_FLAG.inv())
                firmwareVersion = "${if (isOpenBbs) "OpenBBS" else "bbs-fw"} $major.$minor.$patch"
                isConnected = true
            }
        }
        return size
    }

    private fun processConfig(): Int {
        if (rx.size <= 3) return KEEP
        val version = at(2)
        val size = at(3)
        if (version < Configuration.MIN_VERSION || version > Configuration.MAX_VERSION || size != Configuration.byteSize(version)) {
            return DISCARD
        }
        val messageSize = 4 + size + 1
        if (rx.size < messageSize) return KEEP

        if (checksum(messageSize - 1) == at(messageSize - 1)) {
            val buf = ByteArray(size) { rx[4 + it] }
            Configuration.parse(version, buf, controller)?.let { readConfig?.complete(it) }
        }
        return messageSize
    }

    private fun processWriteResponse(): Int {
        if (rx.size < 2) return KEEP
        return when (at(1)) {
            OPCODE_WRITE_EVTLOG_ENABLE -> if (rx.size < 4) KEEP else 4
            OPCODE_WRITE_CONFIG -> processWriteResult { writeConfig }
            OPCODE_WRITE_RESET_CONFIG -> processWriteResult { resetConfig }
            OPCODE_WRITE_ADC_VOLTAGE_CALIBRATION -> {
                if (rx.size < 5) KEEP else {
                    voltageCalibration?.complete(true)
                    5
                }
            }
            else -> DISCARD
        }
    }

    private inline fun processWriteResult(target: () -> CompletableDeferred<Boolean>?): Int {
        val size = 4
        if (rx.size < size) return KEEP
        if (checksum(size - 1) != at(size - 1)) return DISCARD
        target()?.complete(at(2) != 0)
        return size
    }

    private fun processEventLogEntry(): Int {
        if (at(0) == EVENT_LOG_ENTRY) {
            val size = 3
            if (rx.size < size) return KEEP
            if (checksum(size - 1) != at(size - 1)) return DISCARD
            onEventLog?.invoke(EventLogEntry(at(1), null, now()))
            return size
        } else {
            val size = 5
            if (rx.size < size) return KEEP
            if (checksum(size - 1) != at(size - 1)) return DISCARD
            // data is a signed 16 bit value in firmware
            val data = ((at(2) shl 8) or at(3)).toShort().toInt()
            onEventLog?.invoke(EventLogEntry(at(1), data, now()))
            return size
        }
    }

    private fun checksum(length: Int): Int {
        var sum = 0
        for (i in 0 until length) sum += at(i)
        return sum and 0xff
    }

    private fun send(body: ByteArray) {
        var sum = 0
        for (b in body) sum += b.toInt() and 0xff
        write(body + sum.toByte())
    }

    private fun sendReadRequest(opcode: Int) = send(byteArrayOf(REQUEST_TYPE_READ.toByte(), opcode.toByte()))

    private fun sendEventLogEnable(enable: Boolean) =
        send(byteArrayOf(REQUEST_TYPE_WRITE.toByte(), OPCODE_WRITE_EVTLOG_ENABLE.toByte(), if (enable) 1 else 0))

    companion object {
        private const val REQUEST_TYPE_READ = 0x01
        private const val REQUEST_TYPE_WRITE = 0x02

        private const val RESPONSE_TYPE_READ = 0x01
        private const val RESPONSE_TYPE_WRITE = 0x02

        private const val EVENT_LOG_ENTRY = 0xee
        private const val EVENT_LOG_DATA_ENTRY = 0xed

        private const val OPCODE_READ_FW_VERSION = 0x01
        private const val OPCODE_READ_EVTLOG_ENABLE = 0x02
        private const val OPCODE_READ_CONFIG = 0x03

        private const val OPCODE_WRITE_EVTLOG_ENABLE = 0xf0
        private const val OPCODE_WRITE_CONFIG = 0xf1
        private const val OPCODE_WRITE_RESET_CONFIG = 0xf2
        private const val OPCODE_WRITE_ADC_VOLTAGE_CALIBRATION = 0xf3

        private const val OPENBBS_VARIANT_FLAG = 0x80

        private const val KEEP = 0
        private const val DISCARD = -1
    }
}

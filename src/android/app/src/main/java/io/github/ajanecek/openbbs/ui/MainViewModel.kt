/*
 * OpenBBS Tool for Android
 *
 * Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */
package io.github.ajanecek.openbbs.ui

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.ajanecek.openbbs.core.BbsConnection
import io.github.ajanecek.openbbs.core.ConfigXml
import io.github.ajanecek.openbbs.core.Configuration
import io.github.ajanecek.openbbs.core.Controller
import io.github.ajanecek.openbbs.core.EventLogEntry
import io.github.ajanecek.openbbs.core.ValidationException
import io.github.ajanecek.openbbs.usb.UsbSerial
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ConnState { Disconnected, Connecting, Connected }

class Message(val title: String, val text: String)
class Confirm(val title: String, val text: String, val onYes: () -> Unit)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val usb = UsbSerial(app)

    var config by mutableStateOf(Configuration(useFreedomUnits = prefs.getBoolean(PREF_FREEDOM, false)))
        private set

    /** Incremented when settings are replaced from outside the form (read, open, reset), text fields reload on change. */
    var revision by mutableIntStateOf(0)
        private set

    var connState by mutableStateOf(ConnState.Disconnected)
        private set
    var controller by mutableStateOf(Controller.Unknown)
        private set
    var firmware by mutableStateOf("")
        private set
    var configVersion by mutableIntStateOf(0)
        private set

    var devices by mutableStateOf(listOf<UsbSerial.Device>())
        private set
    var selectedDeviceId by mutableStateOf<String?>(null)

    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<Message?>(null)
    var confirm by mutableStateOf<Confirm?>(null)

    val log = mutableStateListOf<EventLogEntry>()

    /** Text fields which currently hold something that is not a number, by label. */
    private val invalidFields = mutableStateMapOf<String, String>()

    private var connection: BbsConnection? = null
    private var connectJob: Job? = null

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshDevices()
    }

    init {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        // system broadcasts, no export flag needed for them
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            app.registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            app.registerReceiver(usbReceiver, filter)
        }
        refreshDevices()
    }

    override fun onCleared() {
        try {
            getApplication<Application>().unregisterReceiver(usbReceiver)
        } catch (_: Exception) {
        }
        connection?.disconnect()
        usb.close()
    }

    val isConnected get() = connState == ConnState.Connected

    // ---- editing

    fun edit(change: (Configuration) -> Configuration) {
        config = change(config)
    }

    /** Edit which changes other fields than the one touched, text fields are reloaded. */
    fun editAndReload(change: (Configuration) -> Configuration) {
        config = change(config)
        reload()
    }

    private fun reload() {
        invalidFields.clear()
        revision++
    }

    fun setFieldInvalid(key: String, label: String?) {
        if (label == null) invalidFields.remove(key) else invalidFields[key] = label
    }

    fun setFreedomUnits(on: Boolean) {
        if (config.useFreedomUnits != on) {
            prefs.edit().putBoolean(PREF_FREEDOM, on).apply()
            editAndReload { it.copy(useFreedomUnits = on) }
        }
    }

    private fun error(text: String, title: String = "Error") {
        message = Message(title, text)
    }

    /** Checks that every field holds a number within limits, shows what is wrong otherwise. */
    fun validate(): Boolean {
        invalidFields.values.firstOrNull()?.let {
            error("$it is not a valid number.", "Validation Error")
            return false
        }
        return try {
            config.validate()
            true
        } catch (e: ValidationException) {
            error(e.message ?: "Invalid configuration.", "Validation Error")
            false
        }
    }

    // ---- connection

    fun refreshDevices() {
        devices = usb.devices()
        if (devices.none { it.id == selectedDeviceId }) {
            selectedDeviceId = devices.firstOrNull()?.id
        }
    }

    fun connect() {
        if (connState != ConnState.Disconnected) return
        refreshDevices()
        val device = devices.firstOrNull { it.id == selectedDeviceId }
        if (device == null) {
            error("No USB serial adapter found. Plug the programming cable into the tablet with a USB OTG adapter.")
            return
        }
        if (!usb.hasPermission(device)) {
            usb.requestPermission(device) { granted ->
                viewModelScope.launch {
                    if (granted) connect() else error("Permission to use the USB adapter was denied.")
                }
            }
            return
        }

        connState = ConnState.Connecting
        connectJob = viewModelScope.launch {
            val conn = BbsConnection({ usb.write(it) })
            conn.onEventLog = { entry -> viewModelScope.launch { addLog(entry) } }
            try {
                val ok = withContext(Dispatchers.IO) {
                    usb.open(device, { conn.onBytes(it) }, { e -> viewModelScope.launch { onConnectionLost(conn, e) } })
                    conn.connect(CONNECT_TIMEOUT_MS)
                }
                if (ok) {
                    connection = conn
                    controller = conn.controller
                    firmware = conn.firmwareVersion
                    configVersion = conn.configVersion
                    connState = ConnState.Connected
                    editAndReload { it.withTarget(conn.controller) }
                } else {
                    usb.close()
                    connState = ConnState.Disconnected
                    error("No answer from controller. Check the cable, then press Connect and power on the controller.")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { usb.close() }
                connState = ConnState.Disconnected
                throw e
            } catch (e: Exception) {
                usb.close()
                connState = ConnState.Disconnected
                error("Could not open the USB adapter.\n\n" + (e.message ?: e.javaClass.simpleName))
            }
        }
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        val conn = connection
        connection = null
        if (conn != null) {
            viewModelScope.launch(Dispatchers.IO) {
                conn.disconnect()
                usb.close()
            }
        }
        if (connState == ConnState.Connected) {
            connState = ConnState.Disconnected
        }
    }

    private fun onConnectionLost(conn: BbsConnection, e: Exception) {
        if (connection === conn || connState == ConnState.Connecting) {
            disconnect()
            connState = ConnState.Disconnected
            error("Connection to the USB adapter was lost.\n\n" + (e.message ?: e.javaClass.simpleName))
        }
    }

    private fun addLog(entry: EventLogEntry) {
        if (log.size >= MAX_LOG_ENTRIES) {
            log.removeRange(0, MAX_LOG_ENTRIES / 10)
        }
        log.add(entry)
    }

    /** Serial port errors (adapter unplugged) must not crash the application. */
    private fun guarded(action: suspend (BbsConnection) -> Unit) {
        val conn = connection
        if (conn == null || !isConnected) {
            error("Not connected.")
            return
        }
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                action(conn)
            } catch (e: Exception) {
                error("Communication with controller failed, check connection and reconnect.\n\n" + (e.message ?: e.javaClass.simpleName))
            } finally {
                busy = false
            }
        }
    }

    fun readFlash() = guarded { readFlash(it) }

    private suspend fun readFlash(conn: BbsConnection) {
        // Config versions below OPENBBS_MIN_VERSION are shared with upstream bbs-fw and can be read from either.
        val version = conn.configVersion
        val supported = version in Configuration.MIN_VERSION..Configuration.MAX_VERSION &&
            (conn.isOpenBbs || version < Configuration.OPENBBS_MIN_VERSION)
        if (!supported) {
            error("The configuration format of firmware $firmware is not supported by this version of OpenBBS Tool, configuration can not be read from flash.")
            return
        }
        val cfg = withContext(Dispatchers.IO) { conn.readConfiguration(IO_TIMEOUT_MS) }
        if (cfg != null) {
            prefs.edit().putBoolean(PREF_FREEDOM, cfg.useFreedomUnits).apply()
            editAndReload { it.updatedFrom(cfg).withTarget(conn.controller) }
        } else {
            error("Failed to read configuration from flash, timeout occured.")
        }
    }

    fun writeFlash() = guarded { conn ->
        // Limits depend on controller type, always validate against the connected controller.
        edit { it.withTarget(conn.controller) }
        if (!validate()) return@guarded
        if (!conn.isOpenBbs || conn.configVersion != Configuration.CURRENT_VERSION) {
            error("Configuration can only be written to a controller running the OpenBBS firmware version matching this tool. Connected controller runs $firmware.\n\nConfiguration can still be read from it and saved to file, flash OpenBBS firmware and then write the configuration.")
            return@guarded
        }
        val cfg = config
        when (withContext(Dispatchers.IO) { conn.writeConfiguration(cfg, IO_TIMEOUT_MS) }) {
            true -> message = Message("Success", "Configuration written.\n\nPower cycle the controller (turn the display off and on, or disconnect the battery) before riding, several settings are only applied at startup.")
            false -> error("Controller rejected the configuration or failed to store it. Check that all values are within limits and try again.")
            null -> error("Failed to write configuration to flash, timeout occured.")
        }
    }

    fun resetFlash() {
        if (!isConnected) {
            error("Not connected.")
            return
        }
        confirm = Confirm("Reset Configuration", "This will erase the configuration stored in the controller and replace it with default values.\n\nContinue?") {
            guarded { conn ->
                when (withContext(Dispatchers.IO) { conn.resetConfiguration(IO_TIMEOUT_MS) }) {
                    true -> readFlash(conn)
                    false -> error("Failed to reset configuration, try again.")
                    null -> error("Failed to reset configuration, timeout occured.")
                }
            }
        }
    }

    fun saveVoltageCalibration(text: String) {
        val volts = text.replace(',', '.').toFloatOrNull()
        if (volts == null || volts < 1 || volts > 100) {
            error("Measured Battery Voltage must be in range [1, 100]")
            return
        }
        guarded { conn ->
            when (withContext(Dispatchers.IO) { conn.calibrateBatteryVoltage(volts, 3000) }) {
                true -> message = Message("Success", "Voltage calibration saved!")
                else -> error("Failed to save voltage calibration, timeout occured.")
            }
        }
    }

    fun resetVoltageCalibration() {
        if (!isConnected) {
            error("Not connected.")
            return
        }
        confirm = Confirm("Reset Voltage Calibration", "This will remove the stored battery voltage calibration.\n\nContinue?") {
            guarded { conn ->
                when (withContext(Dispatchers.IO) { conn.calibrateBatteryVoltage(0f, 3000) }) {
                    true -> message = Message("Success", "Voltage calibration reset!")
                    else -> error("Failed to reset voltage calibration, timeout occured.")
                }
            }
        }
    }

    // ---- files

    fun openFile(uri: Uri) {
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { ConfigXml.read(it) }
                        ?: throw java.io.IOException("Could not open file.")
                }
                editAndReload { current ->
                    current.updatedFrom(loaded.copy(useFreedomUnits = current.useFreedomUnits)).withTarget(controller)
                }
            } catch (e: Exception) {
                error("Could not read configuration file.\n\n" + (e.message ?: e.javaClass.simpleName))
            }
        }
    }

    fun saveFile(uri: Uri) = writeText(uri, ConfigXml.write(config), "Could not save configuration file.")

    fun saveLog(uri: Uri) {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val text = log.joinToString("\n") { "${fmt.format(Date(it.timestampMs))}\t${it.level}\t${it.message}" }
        writeText(uri, text, "Could not save log.")
    }

    private fun writeText(uri: Uri, text: String, failure: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?: throw java.io.IOException("Could not open file.")
                    out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                }
            } catch (e: Exception) {
                error(failure + "\n\n" + (e.message ?: e.javaClass.simpleName))
            }
        }
    }

    companion object {
        private const val PREF_FREEDOM = "useFreedomUnits"
        private const val CONNECT_TIMEOUT_MS = 120_000L
        private const val IO_TIMEOUT_MS = 5000L
        private const val MAX_LOG_ENTRIES = 5000
    }
}

/*
 * OpenBBS Tool for Android
 *
 * Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */
package io.github.ajanecek.openbbs.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Build
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import java.io.IOException
import java.util.Locale

/** USB to serial adapter (the programming cable) through the tablet's USB host port. */
class UsbSerial(private val context: Context) {
    class Device(val driver: UsbSerialDriver, val id: String, val name: String, val description: String)

    private val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private var port: UsbSerialPort? = null
    private var io: SerialInputOutputManager? = null

    fun devices(): List<Device> = try {
        UsbSerialProber.getDefaultProber().findAllDrivers(manager).map { d ->
            val dev = d.device
            val chip = d.javaClass.simpleName.removeSuffix("SerialDriver")
            Device(
                d, dev.deviceName,
                dev.productName ?: "USB serial adapter",
                String.format(Locale.US, "%s, %04X:%04X", chip, dev.vendorId, dev.productId)
            )
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun hasPermission(device: Device) = manager.hasPermission(device.driver.device)

    fun requestPermission(device: Device, onResult: (Boolean) -> Unit) {
        val action = context.packageName + ".USB_PERMISSION"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                try {
                    context.unregisterReceiver(this)
                } catch (_: Exception) {
                }
                onResult(manager.hasPermission(device.driver.device))
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, IntentFilter(action))
        }
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val intent = Intent(action).setPackage(context.packageName)
        manager.requestPermission(device.driver.device, PendingIntent.getBroadcast(context, 0, intent, flags))
    }

    /** Opens the adapter at 1200 baud 8N1, the speed of the controller's display port. */
    @Throws(IOException::class)
    fun open(device: Device, onBytes: (ByteArray) -> Unit, onError: (Exception) -> Unit) {
        close()
        val connection = manager.openDevice(device.driver.device) ?: throw IOException("Could not open USB device.")
        val p = device.driver.ports.firstOrNull() ?: throw IOException("USB adapter has no serial port.")
        try {
            p.open(connection)
            p.setParameters(1200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        } catch (e: Exception) {
            try {
                p.close()
            } catch (_: Exception) {
            }
            throw IOException(e.message ?: "Could not open serial port.", e)
        }
        port = p
        io = SerialInputOutputManager(p, object : SerialInputOutputManager.Listener {
            override fun onNewData(data: ByteArray) = onBytes(data)
            override fun onRunError(e: Exception) = onError(e)
        }).also { it.start() }
    }

    @Throws(IOException::class)
    fun write(data: ByteArray) {
        val p = port ?: throw IOException("Not connected.")
        p.write(data, 5000)
    }

    fun close() {
        io?.let {
            it.listener = null
            it.stop()
        }
        io = null
        try {
            port?.close()
        } catch (_: Exception) {
        }
        port = null
    }
}

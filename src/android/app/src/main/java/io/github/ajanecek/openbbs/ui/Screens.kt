/*
 * OpenBBS Tool for Android
 *
 * Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */
@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.ajanecek.openbbs.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.ajanecek.openbbs.core.AssistBaseType
import io.github.ajanecek.openbbs.core.AssistLevel
import io.github.ajanecek.openbbs.core.AssistModeSelect
import io.github.ajanecek.openbbs.core.AssistPasVariant
import io.github.ajanecek.openbbs.core.Configuration
import io.github.ajanecek.openbbs.core.Feature
import io.github.ajanecek.openbbs.core.LightsMode
import io.github.ajanecek.openbbs.core.LogLevel
import io.github.ajanecek.openbbs.core.ThrottleGlobalSpeedLimit
import io.github.ajanecek.openbbs.core.WalkModeData
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private fun kphToMph(kph: Int) = (kph * 0.621371192).roundToInt()
private fun mphToKph(mph: Int) = (mph * 1.609344).roundToInt()

private val screenPadding = Modifier.padding(12.dp)
private val gap = Arrangement.spacedBy(12.dp)

// ---------------------------------------------------------------------------------------------- connection

@Composable
fun ConnectionScreen(vm: MainViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).then(screenPadding), verticalArrangement = gap) {
        Section("USB Serial Adapter") {
            if (vm.devices.isEmpty()) {
                Text("No adapter found. Plug the programming cable into the tablet with a USB OTG adapter.")
            }
            for (d in vm.devices) {
                val enabled = vm.connState == ConnState.Disconnected
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = enabled) { vm.selectedDeviceId = d.id },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = vm.selectedDeviceId == d.id, onClick = { vm.selectedDeviceId = d.id }, enabled = enabled)
                    Column {
                        Text(d.name, fontWeight = FontWeight.Bold)
                        Text(d.description, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Row(horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
                when (vm.connState) {
                    ConnState.Disconnected -> {
                        Button(onClick = { vm.connect() }, enabled = vm.devices.isNotEmpty()) { Text("Connect") }
                        OutlinedButton(onClick = { vm.refreshDevices() }) { Text("Refresh") }
                    }
                    ConnState.Connecting -> {
                        OutlinedButton(onClick = { vm.disconnect() }) { Text("Cancel") }
                        CircularProgressIndicator(Modifier.width(24.dp).height(24.dp), strokeWidth = 3.dp)
                        Text("Waiting for controller, power it on now.")
                    }
                    ConnState.Connected -> {
                        OutlinedButton(onClick = { vm.disconnect() }) { Text("Disconnect") }
                    }
                }
            }
        }

        if (vm.isConnected) {
            Section("Controller") {
                LabeledRow("Connected:") { Text("Yes") }
                LabeledRow("Model:") { Text(vm.controller.name) }
                LabeledRow("Version:") { Text(vm.firmware) }
                LabeledRow("Configuration format:") { Text(vm.configVersion.toString()) }
            }
        }

        Section("How to connect") {
            Text("1. Power off the controller.")
            Text("2. Unplug the display and connect the programming cable in its place.")
            Text("3. Plug the cable into the tablet and press Connect.")
            Text("4. Power on the controller.")
            Text("Then use Read to load the settings from the controller and Write to store them. Power the controller off and on after writing.")
        }
    }
}

// ---------------------------------------------------------------------------------------------- system

@Composable
fun SystemScreen(vm: MainViewModel) {
    val c = vm.config
    val metric = !c.useFreedomUnits
    val shift = c.isFeatureSupported(Feature.ShiftSensor)

    val global: @Composable () -> Unit = {
        Section("Global") {
            IntField(vm, "maxCurrent", "Max Current (A):", c.maxCurrentAmps) { v -> vm.edit { it.copy(maxCurrentAmps = v) } }
            IntField(vm, "ramp", "Current Ramp (A/s):", c.currentRampAmpsSecond) { v -> vm.edit { it.copy(currentRampAmpsSecond = v) } }
            FloatField(vm, "maxBattery", "Max Battery Voltage (V):", c.maxBatteryVolts) { v -> vm.edit { it.copy(maxBatteryVolts = v) } }
            IntField(vm, "lvc", "Low Voltage Cutoff (V):", c.lowCutoffVolts) { v -> vm.edit { it.copy(lowCutoffVolts = v) } }
            if (metric) {
                IntField(vm, "maxSpeed", "Max Speed (km/h):", c.maxSpeedKph) { v -> vm.edit { it.copy(maxSpeedKph = v) } }
            } else {
                IntField(vm, "maxSpeed", "Max Speed (mph):", kphToMph(c.maxSpeedKph)) { v -> vm.edit { it.copy(maxSpeedKph = mphToKph(v)) } }
            }
        }
    }
    val throttle: @Composable () -> Unit = {
        Section("Throttle") {
            IntField(vm, "thrStart", "Start Voltage (mV):", c.throttleStartMillivolts) { v -> vm.edit { it.copy(throttleStartMillivolts = v) } }
            IntField(vm, "thrEnd", "End Voltage (mV):", c.throttleEndMillivolts) { v -> vm.edit { it.copy(throttleEndMillivolts = v) } }
            IntField(vm, "thrStartCur", "Start Current (%):", c.throttleStartPercent) { v -> vm.edit { it.copy(throttleStartPercent = v) } }
            DropdownRow("Global Speed Limit Options:", c.throttleGlobalSpeedLimit, ThrottleGlobalSpeedLimit.entries, text = { it.label }) { v ->
                vm.edit { it.copy(throttleGlobalSpeedLimit = v) }
            }
            IntField(vm, "thrGsl", "Global Speed Limit (%):", c.throttleGlobalSpeedLimitPercent) { v -> vm.edit { it.copy(throttleGlobalSpeedLimitPercent = v) } }
        }
    }
    val pas: @Composable () -> Unit = {
        Section("Pedal Assist") {
            DropdownRow("Start Delay (\u00B0):", c.pasStartDelayPulses * 15, (0..24).map { it * 15 }) { v ->
                vm.edit { it.copy(pasStartDelayPulses = v / 15) }
            }
            IntField(vm, "pasStop", "Stop Delay (ms):", c.pasStopDelayMilliseconds) { v -> vm.edit { it.copy(pasStopDelayMilliseconds = v) } }
            IntField(vm, "pasKeep", "Keep Current (%):", c.pasKeepCurrentPercent) { v -> vm.edit { it.copy(pasKeepCurrentPercent = v) } }
            IntField(vm, "pasKeepRpm", "Keep Current Cadence (rpm):", c.pasKeepCurrentCadenceRpm) { v -> vm.edit { it.copy(pasKeepCurrentCadenceRpm = v) } }
        }
    }
    val features: @Composable () -> Unit = {
        Section("Features") {
            // Pretension requires the speed sensor.
            SwitchRow("Speed Sensor:", c.useSpeedSensor) { v ->
                vm.edit { it.copy(useSpeedSensor = v, usePretension = it.usePretension && v) }
            }
            SwitchRow("Shift Sensor:", c.useShiftSensor, enabled = shift) { v -> vm.edit { it.copy(useShiftSensor = v) } }
            SwitchRow("Walk Mode:", c.usePushWalk) { v -> vm.edit { it.copy(usePushWalk = v) } }
            DropdownRow("Temperature Sensor:", c.useTemperatureSensor, c.temperatureSensorOptions, text = { it.name }) { v ->
                vm.edit { it.copy(useTemperatureSensor = v) }
            }
            DropdownRow("Lights Mode:", c.lightsMode, LightsMode.entries, text = { it.label }) { v -> vm.edit { it.copy(lightsMode = v) } }
            SwitchRow("Pretension Chain:", c.usePretension, enabled = c.useSpeedSensor) { v -> vm.edit { it.copy(usePretension = v) } }
            if (metric) {
                IntField(vm, "pretCut", "Pretension Speed Cutoff (km/h):", c.pretensionSpeedCutoffKph, enabled = c.useSpeedSensor) { v ->
                    vm.edit { it.copy(pretensionSpeedCutoffKph = v) }
                }
            } else {
                IntField(vm, "pretCut", "Pretension Speed Cutoff (mph):", kphToMph(c.pretensionSpeedCutoffKph), enabled = c.useSpeedSensor) { v ->
                    vm.edit { it.copy(pretensionSpeedCutoffKph = mphToKph(v)) }
                }
            }
            IntField(vm, "pretCur", "Pretension Current (%):", c.pretensionCurrentPercent, enabled = c.useSpeedSensor) { v ->
                vm.edit { it.copy(pretensionCurrentPercent = v) }
            }
        }
    }
    val speed: @Composable () -> Unit = {
        Section("Speed Sensor") {
            FloatField(vm, "wheel", "Wheel Size (inch):", c.wheelSizeInch) { v -> vm.edit { it.copy(wheelSizeInch = v) } }
            IntField(vm, "signals", "Signals (per rotation):", c.numWheelSensorSignals) { v -> vm.edit { it.copy(numWheelSensorSignals = v) } }
        }
    }
    val shiftSection: @Composable () -> Unit = {
        Section("Shift Sensor") {
            IntField(vm, "shiftDur", "Shift Interrupt Duration (ms):", c.shiftInterruptDuration, enabled = shift) { v -> vm.edit { it.copy(shiftInterruptDuration = v) } }
            IntField(vm, "shiftThr", "Shift Current Threshold (%):", c.shiftInterruptCurrentThresholdPercent, enabled = shift) { v ->
                vm.edit { it.copy(shiftInterruptCurrentThresholdPercent = v) }
            }
            IntField(vm, "shiftFilter", "Shift Sensor Filter Time (ms):", c.shiftSensorDebounceMilliseconds, enabled = shift) { v ->
                vm.edit { it.copy(shiftSensorDebounceMilliseconds = v) }
            }
        }
    }
    val misc: @Composable () -> Unit = {
        Section("Miscellaneous") {
            DropdownRow("Walk Mode Data Display:", c.walkModeDataDisplay, WalkModeData.entries, text = { it.label }) { v ->
                vm.edit { it.copy(walkModeDataDisplay = v) }
            }
        }
    }

    key(vm.revision) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 720.dp
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).then(screenPadding), verticalArrangement = gap) {
                if (wide) {
                    Row(horizontalArrangement = gap) {
                        Column(Modifier.weight(1f), verticalArrangement = gap) { global(); throttle(); pas() }
                        Column(Modifier.weight(1f), verticalArrangement = gap) { features(); speed(); shiftSection(); misc() }
                    }
                } else {
                    global(); throttle(); pas(); features(); speed(); shiftSection(); misc()
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------- assist levels

private fun shortType(l: AssistLevel) = when (l.baseType) {
    AssistBaseType.Disabled -> "Off"
    AssistBaseType.Pas -> "PAS"
    AssistBaseType.Throttle -> "Throttle"
    AssistBaseType.Cruise -> "Cruise"
}

@Composable
fun AssistLevelsScreen(vm: MainViewModel) {
    val c = vm.config
    var sport by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val levels = if (sport) c.sportAssistLevels else c.standardAssistLevels
    val level = levels[selected]

    fun update(reload: Boolean, change: (AssistLevel) -> AssistLevel) {
        val index = selected
        val isSport = sport
        val apply = { cfg: Configuration ->
            val list = (if (isSport) cfg.sportAssistLevels else cfg.standardAssistLevels).toMutableList()
            list[index] = change(list[index])
            if (isSport) cfg.copy(sportAssistLevels = list) else cfg.copy(standardAssistLevels = list)
        }
        if (reload) vm.editAndReload(apply) else vm.edit(apply)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).then(screenPadding), verticalArrangement = gap) {
        Section("Options") {
            DropdownRow("Operation Mode Toggle:", c.assistModeSelection, AssistModeSelect.entries, text = { it.label }) { v ->
                vm.edit { it.copy(assistModeSelection = v) }
            }
            DropdownRow("Startup Assist Level:", c.assistStartupLevel, (0..9).toList()) { v -> vm.edit { it.copy(assistStartupLevel = v) } }
        }

        Section("Assist Levels") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Operation Mode Page:", Modifier.padding(end = 4.dp))
                FilterChip(selected = !sport, onClick = { sport = false }, label = { Text("Standard") })
                FilterChip(selected = sport, onClick = { sport = true }, label = { Text("Sport") })
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                levels.forEachIndexed { i, l ->
                    FilterChip(selected = i == selected, onClick = { selected = i }, label = {
                        Column(Modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Level $i", fontWeight = FontWeight.Bold)
                            Text(shortType(l), style = MaterialTheme.typography.labelSmall)
                        }
                    })
                }
            }
            HorizontalDivider()

            val id = (if (sport) "sport" else "std") + selected
            key(vm.revision, sport, selected) {
                Text("Level $selected", style = MaterialTheme.typography.titleMedium)
                DropdownRow("Type:", level.baseType, AssistBaseType.entries, text = { it.label }) { v -> update(true) { it.withBaseType(v) } }

                when (level.baseType) {
                    AssistBaseType.Disabled -> {}
                    AssistBaseType.Pas -> {
                        val variants = AssistPasVariant.entries.filter { it != AssistPasVariant.Torque || c.isFeatureSupported(Feature.TorqueSensor) }
                        val variable = level.pasVariant == AssistPasVariant.Variable
                        DropdownRow("Variant:", level.pasVariant, variants, text = { it.label }) { v -> update(true) { it.withPasVariant(v) } }
                        if (level.pasVariant == AssistPasVariant.Torque) {
                            FloatField(vm, "$id.torque", "Torque Amplification:", level.torqueAmplificationFactor) { v -> update(false) { it.copy(torqueAmplificationFactor = v) } }
                        }
                        IntField(vm, "$id.current", "Max Current (%):", level.maxCurrentPercent) { v -> update(false) { it.copy(maxCurrentPercent = v) } }
                        IntField(vm, "$id.cadence", "Max Cadence (%):", level.maxCadencePercent) { v -> update(false) { it.copy(maxCadencePercent = v) } }
                        IntField(vm, "$id.speed", "Max Speed (%):", level.maxSpeedPercent) { v -> update(false) { it.copy(maxSpeedPercent = v) } }
                        if (!variable) {
                            SwitchRow("Enable Throttle:", level.isThrottleEnabled) { v -> update(false) { it.withThrottleEnabled(v) } }
                            SwitchRow("Throttle Overrides Cadence:", level.isCadenceOverride, enabled = level.isThrottleEnabled) { v -> update(false) { it.withCadenceOverride(v) } }
                            SwitchRow("Throttle Overrides Speed:", level.isSpeedOverride, enabled = level.isThrottleEnabled) { v -> update(false) { it.withSpeedOverride(v) } }
                            IntField(vm, "$id.throttle", "Max Throttle Current (%):", level.maxThrottlePercent, enabled = level.isThrottleEnabled) { v ->
                                update(false) { it.copy(maxThrottlePercent = v) }
                            }
                        }
                    }
                    AssistBaseType.Throttle -> {
                        IntField(vm, "$id.throttle", "Max Current (%):", level.maxThrottlePercent) { v -> update(false) { it.copy(maxThrottlePercent = v) } }
                        IntField(vm, "$id.cadence", "Max Cadence (%):", level.maxCadencePercent) { v -> update(false) { it.copy(maxCadencePercent = v) } }
                        IntField(vm, "$id.speed", "Max Speed (%):", level.maxSpeedPercent) { v -> update(false) { it.copy(maxSpeedPercent = v) } }
                    }
                    AssistBaseType.Cruise -> {
                        IntField(vm, "$id.current", "Max Current (%):", level.maxCurrentPercent) { v -> update(false) { it.copy(maxCurrentPercent = v) } }
                        IntField(vm, "$id.cadence", "Max Cadence (%):", level.maxCadencePercent) { v -> update(false) { it.copy(maxCadencePercent = v) } }
                        IntField(vm, "$id.speed", "Max Speed (%):", level.maxSpeedPercent) { v -> update(false) { it.copy(maxSpeedPercent = v) } }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------- calibration

@Composable
fun CalibrationScreen(vm: MainViewModel) {
    var volts by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).then(screenPadding), verticalArrangement = gap) {
        Section("Battery Voltage") {
            Text("Measure the battery voltage with a multimeter while the controller is powered and enter it here. The controller stores the correction for its own voltage reading.")
            LabeledRow("Measured Battery Voltage (V):") {
                OutlinedTextField(
                    value = volts,
                    onValueChange = { t -> volts = t.replace(',', '.').filter { it.isDigit() || it == '.' }.take(6) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                    modifier = Modifier.width(112.dp)
                )
            }
            Row(horizontalArrangement = gap) {
                Button(onClick = { vm.saveVoltageCalibration(volts) }, enabled = vm.isConnected && !vm.busy) { Text("Save") }
                OutlinedButton(onClick = { vm.resetVoltageCalibration() }, enabled = vm.isConnected && !vm.busy) { Text("Reset") }
            }
            if (!vm.isConnected) {
                Text("Connect to a controller first.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------- event log

@Composable
fun EventLogScreen(vm: MainViewModel) {
    var minLevel by rememberSaveable { mutableStateOf(LogLevel.Info) }
    var filter by rememberSaveable { mutableStateOf("") }
    var tail by rememberSaveable { mutableStateOf(true) }
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }
    val listState = rememberLazyListState()

    val entries = vm.log.filter { it.level.ordinal >= minLevel.ordinal && (filter.isEmpty() || it.message.contains(filter, ignoreCase = true)) }

    LaunchedEffect(entries.size, tail) {
        if (tail && entries.isNotEmpty()) listState.scrollToItem(entries.size - 1)
    }

    Column(Modifier.fillMaxSize().then(screenPadding)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = { vm.log.clear() }) { Text("Clear") }
            for (l in LogLevel.entries) {
                FilterChip(selected = minLevel == l, onClick = { minLevel = l }, label = { Text(l.name) })
            }
            OutlinedTextField(
                value = filter, onValueChange = { filter = it }, singleLine = true,
                placeholder = { Text("Filter") }, modifier = Modifier.width(200.dp)
            )
            Text("Tail Log")
            Switch(checked = tail, onCheckedChange = { tail = it })
            Text("${entries.size}")
        }
        Spacer(Modifier.height(8.dp))
        if (entries.isEmpty()) {
            Text(
                if (vm.isConnected) "No events yet." else "Events are shown while a controller is connected. The display has to be unplugged for this, the cable uses its connector.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            items(entries) { e ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(timeFormat.format(Date(e.timestampMs)), Modifier.width(104.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    Text(
                        e.level.name, Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold,
                        color = when (e.level) {
                            LogLevel.Error -> MaterialTheme.colorScheme.error
                            LogLevel.Warning -> MaterialTheme.colorScheme.tertiary
                            LogLevel.Info -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Text(e.message, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

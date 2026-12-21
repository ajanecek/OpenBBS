/*
 * OpenBBS Tool for Android
 *
 * Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */
@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.ajanecek.openbbs

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ajanecek.openbbs.ui.AssistLevelsScreen
import io.github.ajanecek.openbbs.ui.CalibrationScreen
import io.github.ajanecek.openbbs.ui.ConnState
import io.github.ajanecek.openbbs.ui.ConnectionScreen
import io.github.ajanecek.openbbs.ui.EventLogScreen
import io.github.ajanecek.openbbs.ui.MainViewModel
import io.github.ajanecek.openbbs.ui.SystemScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val dark = isSystemInDarkTheme()
            val colors = if (dark) darkColorScheme(primary = Color(0xFF9CCAFF)) else lightColorScheme(primary = Color(0xFF1F4E79))
            MaterialTheme(colorScheme = colors) {
                OpenBbsApp()
            }
        }
    }
}

private val tabs = listOf("Connection", "System", "Assist Levels", "Calibration", "Event Log")

@Composable
fun OpenBbsApp(vm: MainViewModel = viewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }

    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.openFile(uri) }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/xml")) { uri -> if (uri != null) vm.saveFile(uri) }
    val saveLog = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri -> if (uri != null) vm.saveLog(uri) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshDevices() }

    // Keep the screen on while connected, the controller has to be powered the whole time.
    val view = LocalView.current
    val connected = vm.isConnected
    DisposableEffect(connected) {
        view.keepScreenOn = connected
        onDispose { view.keepScreenOn = false }
    }

    val status = when (vm.connState) {
        ConnState.Disconnected -> "Not connected"
        ConnState.Connecting -> "Connecting\u2026"
        ConnState.Connected -> "${vm.controller.name}, ${vm.firmware}"
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text("OpenBBS Tool")
                            Text(status, style = MaterialTheme.typography.labelMedium)
                        }
                    },
                    actions = {
                        TextButton(onClick = { vm.readFlash() }, enabled = connected && !vm.busy) { Text("Read") }
                        TextButton(onClick = { vm.writeFlash() }, enabled = connected && !vm.busy) { Text("Write") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Menu") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Open\u2026") }, onClick = {
                                    menu = false
                                    openFile.launch(arrayOf("*/*"))
                                })
                                DropdownMenuItem(text = { Text("Save As\u2026") }, onClick = {
                                    menu = false
                                    if (vm.validate()) saveFile.launch("openbbs.xml")
                                })
                                DropdownMenuItem(text = { Text("Save Log\u2026") }, onClick = {
                                    menu = false
                                    saveLog.launch("openbbs-log.txt")
                                })
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text("Reset Controller Settings\u2026") }, enabled = connected && !vm.busy, onClick = {
                                    menu = false
                                    vm.resetFlash()
                                })
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text(if (vm.config.useFreedomUnits) "Units: Imperial \u2713" else "Units: Imperial") }, onClick = {
                                    menu = false
                                    vm.setFreedomUnits(true)
                                })
                                DropdownMenuItem(text = { Text(if (!vm.config.useFreedomUnits) "Units: Metric \u2713" else "Units: Metric") }, onClick = {
                                    menu = false
                                    vm.setFreedomUnits(false)
                                })
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text("About") }, onClick = {
                                    menu = false
                                    about = true
                                })
                            }
                        }
                    }
                )
                ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                    tabs.forEachIndexed { i, title ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title) })
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                0 -> ConnectionScreen(vm)
                1 -> SystemScreen(vm)
                2 -> AssistLevelsScreen(vm)
                3 -> CalibrationScreen(vm)
                else -> EventLogScreen(vm)
            }
        }
    }

    vm.message?.let { m ->
        AlertDialog(
            onDismissRequest = { vm.message = null },
            title = { Text(m.title) },
            text = { Text(m.text) },
            confirmButton = { TextButton(onClick = { vm.message = null }) { Text("OK") } }
        )
    }

    vm.confirm?.let { c ->
        AlertDialog(
            onDismissRequest = { vm.confirm = null },
            title = { Text(c.title) },
            text = { Text(c.text) },
            confirmButton = {
                TextButton(onClick = {
                    vm.confirm = null
                    c.onYes()
                }) { Text("Yes") }
            },
            dismissButton = { TextButton(onClick = { vm.confirm = null }) { Text("No") } }
        )
    }

    if (about) {
        AlertDialog(
            onDismissRequest = { about = false },
            title = { Text("About OpenBBS Tool") },
            text = {
                Text(
                    "OpenBBS Tool for Android ${BuildConfig.VERSION_NAME}\n\n" +
                        "OpenBBS by Alex Janecek, developed with assistance from Claude (Anthropic).\n\n" +
                        "Based on bbs-fw by Daniel Nilsson\nhttps://github.com/danielnilsson9/bbs-fw\n\n" +
                        "Uses usb-serial-for-android by mik3y and contributors (MIT License).\n\n" +
                        "Released under the GPL License, Version 3."
                )
            },
            confirmButton = { TextButton(onClick = { about = false }) { Text("OK") } }
        )
    }
}

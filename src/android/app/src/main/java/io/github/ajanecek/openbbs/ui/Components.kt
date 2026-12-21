/*
 * OpenBBS Tool for Android
 *
 * Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */
package io.github.ajanecek.openbbs.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
fun LabeledRow(label: String, enabled: Boolean = true, control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            Modifier.weight(1f).padding(end = 12.dp),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f)
        )
        control()
    }
}

/**
 * Text is kept by the field while it is edited so half typed numbers are not rewritten. A field holding something
 * which is not a number is reported to the view model, nothing is written or saved until it is corrected.
 */
@Composable
private fun NumberField(
    vm: MainViewModel, key: String, label: String, initial: String, enabled: Boolean,
    decimal: Boolean, onText: (String) -> Boolean
) {
    var text by remember { mutableStateOf(initial) }
    var valid by remember { mutableStateOf(true) }
    DisposableEffect(key) {
        onDispose { vm.setFieldInvalid(key, null) }
    }
    LabeledRow(label, enabled) {
        OutlinedTextField(
            value = text,
            onValueChange = { input ->
                val cleaned = input.replace(',', '.').filter { it.isDigit() || (decimal && it == '.') }.take(7)
                text = cleaned
                valid = onText(cleaned)
                vm.setFieldInvalid(key, if (valid) null else label)
            },
            isError = !valid,
            enabled = enabled,
            singleLine = true,
            textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.End),
            keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
            modifier = Modifier.width(112.dp)
        )
    }
}

@Composable
fun IntField(vm: MainViewModel, key: String, label: String, value: Int, enabled: Boolean = true, onChange: (Int) -> Unit) {
    NumberField(vm, key, label, value.toString(), enabled, decimal = false) { t ->
        val v = t.toIntOrNull()
        if (v != null) onChange(v)
        v != null
    }
}

fun formatFloat(f: Float): String {
    val s = f.toString()
    return if (s.endsWith(".0")) s.dropLast(2) else s
}

@Composable
fun FloatField(vm: MainViewModel, key: String, label: String, value: Float, enabled: Boolean = true, onChange: (Float) -> Unit) {
    NumberField(vm, key, label, formatFloat(value), enabled, decimal = true) { t ->
        val v = t.toFloatOrNull()
        if (v != null) onChange(v)
        v != null
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    LabeledRow(label, enabled) {
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
fun <T> DropdownRow(
    label: String, value: T, options: List<T>, enabled: Boolean = true,
    text: (T) -> String = { it.toString() }, onSelect: (T) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    LabeledRow(label, enabled) {
        Box {
            OutlinedButton(onClick = { open = true }, enabled = enabled) {
                Text(text(value) + "  \u25BE")
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (option in options) {
                    DropdownMenuItem(text = { Text(text(option)) }, onClick = {
                        open = false
                        onSelect(option)
                    })
                }
            }
        }
    }
}

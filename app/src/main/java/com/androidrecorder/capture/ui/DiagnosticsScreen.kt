package com.androidrecorder.capture.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.audio.SourceChoice

class DiagnosticsActions(
    val onGrantPermissions: () -> Unit,
    val onSelectDevice: (Int) -> Unit,
    val onSelectRate: (Int) -> Unit,
    val onSelectSource: (SourceChoice) -> Unit,
    val onStart: () -> Unit,
    val onStop: () -> Unit,
)

@Composable
fun DiagnosticsScreen(state: DiagnosticsUiState, actions: DiagnosticsActions, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Diagnostics", style = MaterialTheme.typography.headlineSmall)
        state.autostartNote?.let { Banner(it, isError = it.startsWith("Autostart rejected")) }
        PermissionSection(state.permissions, actions.onGrantPermissions)
        DeviceSection(state, actions.onSelectDevice)
        RateSection(state, actions.onSelectRate)
        SourceSection(state, actions.onSelectSource)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = actions.onStart, enabled = state.canStart) { Text("Start") }
            OutlinedButton(onClick = actions.onStop, enabled = state.canStop) { Text("Stop") }
        }
        if (!state.serviceBound) Text("Connecting to the capture service…")
        CaptureStatusPanel(state)
    }
}

@Composable
internal fun PermissionSection(permissions: PermissionState, onGrant: () -> Unit) {
    when {
        !permissions.recordAudio -> Banner(
            if (permissions.recordAudioBlocked) {
                "Microphone permission was denied permanently. Grant it in the app settings."
            } else {
                "Microphone permission is required to record."
            },
            isError = true,
        ) {
            Button(onClick = onGrant) { Text(if (permissions.recordAudioBlocked) "Open settings" else "Grant permissions") }
        }
        !permissions.notifications -> Banner(
            "Notifications are off: the Stop action will not be shown while the app is in the background.",
            isError = false,
        ) {
            OutlinedButton(onClick = onGrant) { Text("Allow notifications") }
        }
    }
}

@Composable
private fun DeviceSection(state: DiagnosticsUiState, onSelect: (Int) -> Unit) {
    SectionTitle("USB input")
    if (state.devices.isEmpty()) {
        Text("No USB audio input attached.")
        return
    }
    Column {
        state.devices.forEach { device ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = device.id == state.selectedDeviceId,
                        enabled = state.canEditSelection,
                        role = Role.RadioButton,
                        onClick = { onSelect(device.id) },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = device.id == state.selectedDeviceId, onClick = null, enabled = state.canEditSelection)
                Column(Modifier.padding(start = 8.dp)) {
                    Text("${device.name} (id ${device.id})")
                    Text(
                        "Advertised rates: ${DiagnosticsFormat.rates(device.sampleRates)}; " +
                            "channels: ${device.channelCounts.ifEmpty { listOf("not declared") }.joinToString()}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RateSection(state: DiagnosticsUiState, onSelect: (Int) -> Unit) {
    SectionTitle("Requested sample rate")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DiagnosticsUiState.RATES.forEach { rate ->
            val suffix = if (state.rateNotAdvertised(rate)) " (not advertised)" else ""
            FilterChip(
                selected = rate == state.sampleRate,
                onClick = { onSelect(rate) },
                enabled = state.canEditSelection,
                label = { Text(DiagnosticsFormat.rate(rate) + suffix) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceSection(state: DiagnosticsUiState, onSelect: (SourceChoice) -> Unit) {
    SectionTitle("Requested audio source")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DiagnosticsUiState.SOURCES.forEach { source ->
            FilterChip(
                selected = source == state.source,
                onClick = { onSelect(source) },
                enabled = state.canEditSelection,
                label = { Text(source.name.lowercase()) },
            )
        }
    }
}

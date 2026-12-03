package com.androidrecorder.capture.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.service.CapturePhase

/** Requested values and device-reported values are shown side by side and never merged. */
@Composable
fun CaptureStatusPanel(state: DiagnosticsUiState) {
    val status = state.status
    val started = status.started
    val metrics = state.metrics

    SectionTitle("Capture")
    Field("Phase", status.phase.name.lowercase())
    status.filePaths.forEach { Field("File (shared storage)", it) }
    if (status.phase == CapturePhase.FINISHED) Field("File state", if (status.fileIsFinal) "final" else "NOT final")
    status.stopped?.writerFailure?.let { Banner("A file was not written completely: $it", isError = true) }

    status.routedToRequested?.let { matches ->
        if (!matches && status.routedDevice != null) {
            Banner("Audio is routed to ${status.routedDevice}, not the requested USB input.", isError = true)
        }
    }
    status.warning?.let { Banner(it, isError = false) }
    status.error?.let { Banner(it, isError = true) }
    if (status.stopTimedOut && status.phase != CapturePhase.FINISHED) {
        Banner("The capture thread has not stopped yet; the file is not final.", isError = true)
    }

    SectionTitle("Format")
    Field("Requested rate", started?.let { DiagnosticsFormat.rate(it.requestedRate) } ?: DiagnosticsFormat.rate(state.sampleRate))
    Field("Device-side format", DiagnosticsFormat.deviceFormat(status))
    status.deviceFormat?.let { format ->
        Field("Platform effects", format.effects.ifEmpty { listOf("none reported") }.joinToString())
        if (format.silenced) Banner("The platform reports this capture as silenced.", isError = true)
    }
    started?.let {
        Field("Source", "requested ${it.requestedSource.name.lowercase()}, used ${it.sourceUsed.name.lowercase()}")
        Field(
            "Requested encoding",
            "${it.requestedEncoding.name.lowercase()}, ${it.requestedLayout.name.lowercase()} channels, file ${it.requestedEncoding.fileFormat.name.lowercase()}",
        )
        Field("UNPROCESSED supported", if (it.unprocessedSupported) "yes" else "no")
        Field("Requested device", it.requestedDevice)
    }
    status.routedDevice?.let { Field("Routed device", it) }
    Text(
        "The device-side format comes from the platform. dumpsys media.audio_flinger is authoritative.",
        style = MaterialTheme.typography.bodySmall,
    )

    SectionTitle("Levels")
    metrics.peaks.forEachIndexed { index, peak ->
        val clips = metrics.clipCounts.getOrElse(index) { 0L }
        Field(DiagnosticsFormat.channelLabel(index), "peak ${DiagnosticsFormat.dbfs(peak)}, clipped samples $clips")
    }
    val rate = started?.requestedRate ?: state.sampleRate
    Field("Elapsed", DiagnosticsFormat.duration(metrics.framesWritten, rate))
    Field("Dropped blocks", metrics.droppedBlocks.toString())

    status.stopped?.let { stopped ->
        SectionTitle("Last stop")
        Field("Requested by", status.stopCause?.name?.lowercase() ?: "nobody (engine ended)")
        Field("Engine reason", stopped.reason.name.lowercase())
        Field("Frames", stopped.frames.toString())
        Field("Duration", "${stopped.durationMs} ms")
        Field("Dropped blocks", stopped.droppedBlocks.toString())
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A rounded, raised group of related controls. */
@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun Field(label: String, value: String) {
    Text("$label: $value", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun Banner(text: String, isError: Boolean, action: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (isError) colors.errorContainer else colors.surfaceContainerHigh,
        contentColor = if (isError) colors.onErrorContainer else colors.onSurface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            action?.invoke()
        }
    }
}

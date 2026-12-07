package com.androidrecorder.capture.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-scoped capture state. It outlives [CaptureService] instances, so the result of a capture
 * that ended while nothing was bound (screen off, interface unplugged) is still there afterwards.
 * Written from the main thread only.
 */
object CaptureState {
    private val mutableStatus = MutableStateFlow(CaptureStatus())
    private val mutableMetrics = MutableStateFlow(CaptureMetrics())

    val status: StateFlow<CaptureStatus> = mutableStatus.asStateFlow()
    val metrics: StateFlow<CaptureMetrics> = mutableMetrics.asStateFlow()

    internal fun update(change: (CaptureStatus) -> CaptureStatus) {
        mutableStatus.value = change(mutableStatus.value)
    }

    internal fun setMetrics(metrics: CaptureMetrics) {
        mutableMetrics.value = metrics
    }
}

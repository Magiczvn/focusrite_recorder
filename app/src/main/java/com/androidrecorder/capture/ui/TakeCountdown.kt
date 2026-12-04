package com.androidrecorder.capture.ui

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The 3-2-1 before a video take. [remaining] is the number on screen, null when none runs. Main thread. */
internal class TakeCountdown(private val scope: CoroutineScope, private val onDone: () -> Unit) {
    private val shown = MutableStateFlow<Int?>(null)
    private var job: Job? = null

    val remaining: StateFlow<Int?> = shown.asStateFlow()

    fun start(seconds: Int = SECONDS) {
        cancel()
        job = scope.launch {
            for (s in seconds downTo 1) {
                shown.value = s
                delay(1000)
            }
            shown.value = null
            job = null
            onDone()
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        shown.value = null
    }

    companion object {
        const val SECONDS = 3
    }
}

/** Whether video takes start with the countdown; on by default. */
internal class CountdownSetting(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val value = MutableStateFlow(prefs.getBoolean(KEY, true))

    val enabled: StateFlow<Boolean> = value.asStateFlow()

    fun toggle() {
        value.value = !value.value
        prefs.edit().putBoolean(KEY, value.value).apply()
    }

    private companion object {
        const val FILE = "video_settings"
        const val KEY = "countdown"
    }
}

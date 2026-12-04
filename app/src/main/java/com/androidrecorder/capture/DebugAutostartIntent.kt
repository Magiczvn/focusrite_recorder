package com.androidrecorder.capture

import android.content.Intent
import com.androidrecorder.capture.ui.AutostartRequest

/**
 * The debug-only capture request carried by a launch intent, or null when there is none to act on.
 * Release builds never read the extras (the activity is exported, so they can come from any app), and
 * a reopen from Recents replays the original launch intent, so it is ignored.
 */
internal fun Intent.debugAutostartRequest(): AutostartRequest? {
    if (!BuildConfig.DEBUG) return null
    if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    return runCatching { toAutostartRequest() }
        .getOrElse { AutostartRequest.Rejected("unreadable extras: ${it.javaClass.simpleName}") }
}

private fun Intent.toAutostartRequest(): AutostartRequest = AutostartRequest.parse(
    isDebugBuild = BuildConfig.DEBUG,
    autostart = getBooleanExtra(AutostartRequest.EXTRA_AUTOSTART, false),
    rate = intExtraOrNull(AutostartRequest.EXTRA_RATE),
    source = getStringExtra(AutostartRequest.EXTRA_SOURCE),
    seconds = intExtraOrNull(AutostartRequest.EXTRA_SECONDS),
    deviceId = intExtraOrNull(AutostartRequest.EXTRA_DEVICE_ID),
    encoding = getStringExtra(AutostartRequest.EXTRA_ENCODING),
    layout = getStringExtra(AutostartRequest.EXTRA_LAYOUT),
    output = getStringExtra(AutostartRequest.EXTRA_OUTPUT),
    partMinutes = intExtraOrNull(AutostartRequest.EXTRA_PART_MINUTES),
)

private fun Intent.intExtraOrNull(name: String): Int? = if (hasExtra(name)) getIntExtra(name, 0) else null

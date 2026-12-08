package com.androidrecorder.capture.audio

import android.media.AudioDeviceInfo
import android.media.AudioManager

/** The phone's own microphone, for a capture the caller asked for explicitly; never used as a fallback for a USB input. */
object BuiltInMic {
    fun find(audioManager: AudioManager): AudioDeviceInfo? =
        audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
}

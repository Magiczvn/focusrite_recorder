package com.androidrecorder.capture.playback

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager

/**
 * Where the recordings list plays. The phone speaker is the default: on the S22 Ultra, once a
 * playback stream to the Scarlett stops, its USB audio path fails until it is replugged. Stored by name.
 */
enum class PlaybackOutput(val label: String) {
    SPEAKER("Speaker"),
    BLUETOOTH("Bluetooth"),
    INTERFACE("USB interface"),
    ;

    /**
     * The output to pin playback to, or null to leave routing to the system (when the interface
     * is not attached the system plays on the speaker anyway). Bluetooth with nothing connected
     * falls back to the speaker, never to the system: with the Scarlett attached the system would
     * pick it, and playing through it breaks its USB audio path.
     */
    fun resolve(audio: AudioManager): AudioDeviceInfo? {
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        fun first(types: Set<Int>) = outputs.firstOrNull { it.type in types }
        return when (this) {
            INTERFACE -> first(USB_TYPES)
            SPEAKER -> first(SPEAKER_TYPES)
            BLUETOOTH -> first(BLUETOOTH_TYPES) ?: first(SPEAKER_TYPES)
        }
    }

    companion object {
        private val USB_TYPES = setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET)
        private val SPEAKER_TYPES = setOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        private val BLUETOOTH_TYPES = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)

        private const val FILE = "recordings"
        private const val KEY = "playback_output"

        fun load(context: Context): PlaybackOutput {
            val name = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)
            return entries.firstOrNull { it.name == name } ?: SPEAKER
        }

        fun save(context: Context, output: PlaybackOutput) {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, output.name).apply()
        }
    }
}

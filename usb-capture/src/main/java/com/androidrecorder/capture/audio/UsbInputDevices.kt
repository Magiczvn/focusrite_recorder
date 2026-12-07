package com.androidrecorder.capture.audio

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler

/** Capabilities as advertised by the device. Empty lists mean "not declared", not "unsupported". */
data class UsbInputDevice(
    val id: Int,
    val name: String,
    val sampleRates: List<Int>,
    val channelCounts: List<Int>,
    val encodings: List<Int>,
)

fun AudioDeviceInfo.describe(): String = "$productName (type=$type id=$id)"

class UsbInputDevices(private val audioManager: AudioManager) {

    fun list(): List<UsbInputDevice> = usbInputs().map {
        UsbInputDevice(
            id = it.id,
            name = it.productName.toString(),
            sampleRates = it.sampleRates.sorted(),
            channelCounts = it.channelCounts.sorted(),
            encodings = it.encodings.toList(),
        )
    }

    fun find(id: Int): AudioDeviceInfo? = usbInputs().firstOrNull { it.id == id }

    /** Calls [onChange] on [handler] whenever an audio device is attached or detached. Close to stop. */
    fun observe(handler: Handler, onChange: (List<UsbInputDevice>) -> Unit): AutoCloseable {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = onChange(list())
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = onChange(list())
        }
        audioManager.registerAudioDeviceCallback(callback, handler)
        return AutoCloseable { audioManager.unregisterAudioDeviceCallback(callback) }
    }

    private fun usbInputs(): List<AudioDeviceInfo> =
        audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).filter { it.type in USB_TYPES }

    private companion object {
        val USB_TYPES = setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET)
    }
}

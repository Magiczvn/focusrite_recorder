package com.androidrecorder.capture.ui

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.audio.UsbInputDevice
import com.androidrecorder.capture.audio.UsbInputDevices
import com.androidrecorder.capture.service.CaptureService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What every screen needs to drive a capture: the bound [CaptureService] and the attached USB inputs.
 * [onChange] runs on the main thread after either changes. Call [close] from `onCleared`.
 */
class CaptureConnection(private val app: Application, private val onChange: () -> Unit = {}) : AutoCloseable {
    private val inputs = UsbInputDevices(app.getSystemService(AudioManager::class.java))
    private val serviceFlow = MutableStateFlow<CaptureService?>(null)
    private val deviceFlow = MutableStateFlow(inputs.list())

    val service: StateFlow<CaptureService?> = serviceFlow.asStateFlow()
    val devices: StateFlow<List<UsbInputDevice>> = deviceFlow.asStateFlow()

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            serviceFlow.value = (binder as? CaptureService.LocalBinder)?.service
            onChange()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceFlow.value = null
            onChange()
        }
    }

    private val deviceWatch = inputs.observe(Handler(Looper.getMainLooper())) {
        deviceFlow.value = it
        onChange()
    }

    init {
        if (!app.bindService(Intent(app, CaptureService::class.java), connection, Context.BIND_AUTO_CREATE)) {
            CaptureLog.line("service_bind_failed")
        }
    }

    override fun close() {
        deviceWatch.close()
        app.unbindService(connection)
    }
}

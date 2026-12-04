package com.androidrecorder.capture

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.androidrecorder.capture.ui.CameraPermission

/**
 * Asks for CAMERA only when the Video tab needs it, never at launch: audio-only users are not asked.
 * Tells a real "don't ask again" from a dismissed dialog the same way as [RecordPermissionRequester].
 * Create it as an activity property so it registers before the activity starts.
 */
class CameraPermissionRequester(private val activity: ComponentActivity, private val onChanged: (CameraPermission) -> Unit) {
    private val prefs by lazy { activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    private var rationaleBeforeRequest: Boolean
        get() = prefs.getBoolean(KEY_RATIONALE_BEFORE, false)
        set(value) = prefs.edit().putBoolean(KEY_RATIONALE_BEFORE, value).apply()

    private var blocked: Boolean
        get() = prefs.getBoolean(KEY_BLOCKED, false)
        set(value) = prefs.edit().putBoolean(KEY_BLOCKED, value).apply()

    private val launcher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val rationaleNow = activity.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        if (!granted && rationaleBeforeRequest && !rationaleNow) blocked = true
        refresh()
    }

    /** The Grant button: the system dialog while it can still show, otherwise the app's settings screen. */
    fun grant() {
        if (blocked) {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
        } else {
            rationaleBeforeRequest = activity.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
            launcher.launch(Manifest.permission.CAMERA)
        }
    }

    fun refresh() {
        val granted = activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted && blocked) blocked = false
        onChanged(CameraPermission(granted = granted, blocked = blocked))
    }

    private companion object {
        const val PREFS = "permissions"
        const val KEY_BLOCKED = "camera_blocked"
        const val KEY_RATIONALE_BEFORE = "camera_rationale_before_request"
    }
}

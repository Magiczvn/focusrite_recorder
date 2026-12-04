package com.androidrecorder.capture

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import com.androidrecorder.capture.ui.PermissionState

/**
 * Asks for RECORD_AUDIO (and notifications on API 33+) and tells a real "don't ask again" from a
 * dismissed dialog. Create it as an activity property so it registers before the activity starts.
 */
class RecordPermissionRequester(private val activity: ComponentActivity, private val onChanged: (PermissionState) -> Unit) {
    // Lazy: the requester is built before the activity has a context.
    private val prefs by lazy { activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    /** Persisted with [blocked]: a rotation during the system dialog must not lose it. */
    private var rationaleBeforeRequest: Boolean
        get() = prefs.getBoolean(KEY_RATIONALE_BEFORE, false)
        set(value) = prefs.edit().putBoolean(KEY_RATIONALE_BEFORE, value).apply()

    /** Once true the system dialog no longer shows, so only the app's settings screen can grant it. */
    private var blocked: Boolean
        get() = prefs.getBoolean(KEY_BLOCKED, false)
        set(value) = prefs.edit().putBoolean(KEY_BLOCKED, value).apply()

    private val launcher = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // "Don't ask again" is a denial, after a rationale was due, that leaves no rationale. A dialog
        // dismissed by tapping outside leaves the rationale as it was, so it does not count.
        val rationaleNow = activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        if (!isGranted(Manifest.permission.RECORD_AUDIO) && rationaleBeforeRequest && !rationaleNow) blocked = true
        refresh()
    }

    fun request() {
        rationaleBeforeRequest = activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        val permissions = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        launcher.launch(permissions.toTypedArray())
    }

    /** The Grant button: the system dialog while it can still show, otherwise the app's settings screen. */
    fun grant() {
        if (blocked) {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
        } else {
            request()
        }
    }

    fun refresh() {
        val recordAudio = isGranted(Manifest.permission.RECORD_AUDIO)
        if (recordAudio && blocked) blocked = false
        onChanged(
            PermissionState(
                recordAudio = recordAudio,
                // Covers both the runtime permission (API 33+) and notifications switched off in settings.
                notifications = NotificationManagerCompat.from(activity).areNotificationsEnabled(),
                recordAudioBlocked = blocked,
            ),
        )
    }

    fun hasRecordAudio(): Boolean = isGranted(Manifest.permission.RECORD_AUDIO)

    private fun isGranted(permission: String): Boolean =
        activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val PREFS = "permissions"
        const val KEY_BLOCKED = "record_audio_blocked"
        const val KEY_RATIONALE_BEFORE = "record_audio_rationale_before_request"
    }
}

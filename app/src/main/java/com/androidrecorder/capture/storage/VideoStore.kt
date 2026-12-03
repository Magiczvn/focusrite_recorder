package com.androidrecorder.capture.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
import androidx.camera.video.MediaStoreOutputOptions

/**
 * Where the camera's MP4 goes: Movies/UsbCapture, named like the take's WAV. CameraX inserts the
 * entry as pending and publishes it when the recording finalises, so a crash leaves nothing visible.
 */
object VideoStore {
    val RELATIVE_DIR = "${Environment.DIRECTORY_MOVIES}/UsbCapture"

    fun outputOptions(resolver: ContentResolver, take: TakeName): MediaStoreOutputOptions {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${take.session}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, RELATIVE_DIR)
        }
        return MediaStoreOutputOptions.Builder(resolver, MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY))
            .setContentValues(values)
            .build()
    }
}

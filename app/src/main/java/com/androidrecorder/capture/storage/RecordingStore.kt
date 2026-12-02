package com.androidrecorder.capture.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.IOException
import java.nio.channels.FileChannel
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * [relativePath] is relative to shared storage (reachable as /sdcard/<relativePath> over adb).
 * Closing [channel] also closes the underlying file descriptor.
 */
class RecordingTarget(val uri: Uri, val relativePath: String, val channel: FileChannel)

/**
 * Creates recordings under Recordings/UsbCapture through MediaStore.
 * Entries are not marked IS_PENDING, so a file from a killed process stays visible and can be pulled.
 */
class RecordingStore(private val resolver: ContentResolver) {

    fun create(sampleRate: Int, now: LocalDateTime = LocalDateTime.now()): RecordingTarget {
        val name = "usbcapture-${now.format(TIMESTAMP)}-${sampleRate}hz.wav"
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, WAV_MIME)
            put(MediaStore.Audio.Media.RELATIVE_PATH, RELATIVE_DIR)
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore refused to create $name")
        try {
            val descriptor = resolver.openFileDescriptor(uri, "rw")
                ?: throw IOException("could not open $name for writing")
            val channel = ParcelFileDescriptor.AutoCloseOutputStream(descriptor).channel
            return RecordingTarget(uri, storedPath(uri) ?: "$RELATIVE_DIR/$name", channel)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /** MediaStore may rename a file whose name is taken, so read back what it actually stored. */
    private fun storedPath(uri: Uri): String? = runCatching {
        val columns = arrayOf(MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DISPLAY_NAME)
        resolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val directory = cursor.getString(0)?.trimEnd('/') ?: return@use null
            val storedName = cursor.getString(1) ?: return@use null
            "$directory/$storedName"
        }
    }.getOrNull()

    private companion object {
        const val WAV_MIME = "audio/x-wav"
        val RELATIVE_DIR = "${Environment.DIRECTORY_RECORDINGS}/UsbCapture"
        val TIMESTAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    }
}

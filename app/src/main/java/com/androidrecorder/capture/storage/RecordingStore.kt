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
 * Creates recordings under Recordings/UsbCapture (video takes: its Video subfolder) through MediaStore.
 * Entries are not marked IS_PENDING, so a file from a killed process stays visible and can be pulled.
 */
class RecordingStore(private val resolver: ContentResolver) {

    /**
     * Creates the files of one part of a capture session (see [fileName]).
     * Either every file is created or none is left behind.
     */
    fun createPart(take: TakeName, part: Int?, suffixes: List<String?>): List<RecordingTarget> {
        val created = ArrayList<RecordingTarget>(suffixes.size)
        try {
            for (suffix in suffixes) created += create(fileName(take.session, part, suffix), take.folder.relativeDir)
            return created
        } catch (e: Exception) {
            delete(created)
            throw e
        }
    }

    /** Closes and removes [targets]; used when a capture could not start. */
    fun delete(targets: List<RecordingTarget>) = targets.forEach {
        runCatching { it.channel.close() }
        runCatching { resolver.delete(it.uri, null, null) }
    }

    private fun create(name: String, relativeDir: String): RecordingTarget {
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, WAV_MIME)
            put(MediaStore.Audio.Media.RELATIVE_PATH, relativeDir)
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore refused to create $name")
        try {
            val descriptor = resolver.openFileDescriptor(uri, "rw")
                ?: throw IOException("could not open $name for writing")
            val channel = ParcelFileDescriptor.AutoCloseOutputStream(descriptor).channel
            return RecordingTarget(uri, storedPath(uri) ?: "$relativeDir/$name", channel)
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

    companion object {
        /** Default take name, `yyMMdd-HHmmss`; the user may rename it when the recording stops. */
        fun sessionName(now: LocalDateTime): String = now.format(TIMESTAMP)

        /** `<session>[-partNN][-<suffix>].wav`; [part] null leaves the part number out. */
        fun fileName(session: String, part: Int?, suffix: String?): String = buildString {
            append(session)
            part?.let { append("-part").append(it.toString().padStart(2, '0')) }
            suffix?.let { append('-').append(it) }
            append(".wav")
        }

        private const val WAV_MIME = "audio/x-wav"
        internal val RELATIVE_DIR = "${Environment.DIRECTORY_RECORDINGS}/UsbCapture"
        private val TIMESTAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyMMdd-HHmmss")
    }
}

package com.androidrecorder.capture.storage

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/**
 * Video take files. The camera records a silent MP4 into app-private storage ([cameraFile]); once the
 * sound is added the result is published as `Movies/UsbCapture/<take>.mp4`, named like the take's WAV.
 * The final entry stays pending (invisible to other apps) until [publish], so a crash leaves nothing half-written.
 */
object VideoStore {
    val RELATIVE_DIR = "${Environment.DIRECTORY_MOVIES}/UsbCapture"
    private const val CAMERA_DIR = "video-takes"

    fun cameraFile(context: Context, take: TakeName): File =
        File(File(context.noBackupFilesDir, CAMERA_DIR).apply { mkdirs() }, "${take.session}.mp4")

    fun createFinal(resolver: ContentResolver, take: TakeName): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${take.session}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, RELATIVE_DIR)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        return resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("MediaStore refused to create ${take.session}.mp4")
    }

    fun publish(resolver: ContentResolver, uri: Uri) {
        val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
        if (resolver.update(uri, values, null, null) != 1) throw IOException("could not publish $uri")
    }

    fun discard(resolver: ContentResolver, uri: Uri) {
        runCatching { resolver.delete(uri, null, null) }
    }

    /**
     * The take's WAV parts of [track] (null: the stereo file; "inst", "mic") in part order, from the take's
     * folder. Video takes always record one stereo track; their parts only appear at the WAV size limit.
     */
    fun takeWavs(resolver: ContentResolver, take: TakeName, track: String? = null): List<Uri> {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME)
        val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} = ? AND ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?"
        val args = arrayOf(take.folder.relativeDir + "/", "${take.session}%.wav")
        val found = ArrayList<Pair<RecordingName, Uri>>()
        resolver.query(collection, columns, selection, args, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = RecordingName.parse(cursor.getString(1))
                if (name.session == take.session && name.track == track) {
                    found += name to ContentUris.withAppendedId(collection, cursor.getLong(0))
                }
            }
        }
        return found.sortedBy { it.first.part ?: 0 }.map { it.second }
    }
}

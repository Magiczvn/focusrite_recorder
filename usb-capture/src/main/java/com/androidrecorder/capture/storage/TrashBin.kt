package com.androidrecorder.capture.storage

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentUris
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore

/**
 * The app's files in the system trash: what the Library deleted with `MediaStore.createTrashRequest`. Android keeps
 * them for 30 days as hidden `.trashed-<expiry>-<name>` files in the same folder, out of sight of Samsung's
 * Gallery and My Files recycle bins. Restoring and deleting for good go through system requests whose dialog is
 * the user's confirmation. [load] does I/O.
 */
class TrashBin(private val resolver: ContentResolver) {
    private val audio: Uri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val videos: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    fun load(): List<TrashedTake> {
        val wavs = query(audio, listOf(TakeFolder.AUDIO.relativeDir, TakeFolder.VIDEO.relativeDir), isMovie = false)
        val movies = query(videos, listOf(VideoStore.RELATIVE_DIR), isMovie = true)
        return TrashedTake.group(wavs + movies)
    }

    /** Puts every file of [takes] back where it was; null when there is nothing to restore. */
    fun restoreRequest(takes: List<TrashedTake>): PendingIntent? =
        uris(takes).takeIf { it.isNotEmpty() }?.let { MediaStore.createTrashRequest(resolver, it, false) }

    /** Deletes every file of [takes] for good; null when there is nothing to delete. */
    fun deleteRequest(takes: List<TrashedTake>): PendingIntent? =
        uris(takes).takeIf { it.isNotEmpty() }?.let { MediaStore.createDeleteRequest(resolver, it) }

    /** Calls [onChange] on the main thread when either collection changes; close the result to stop. */
    fun observe(onChange: () -> Unit): AutoCloseable {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        resolver.registerContentObserver(audio, true, observer)
        resolver.registerContentObserver(videos, true, observer)
        return AutoCloseable { resolver.unregisterContentObserver(observer) }
    }

    private fun uris(takes: List<TrashedTake>): List<Uri> =
        takes.flatMap { it.files }.map { ContentUris.withAppendedId(if (it.isMovie) videos else audio, it.id) }

    private fun query(collection: Uri, dirs: List<String>, isMovie: Boolean): List<TrashedFile> {
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, dirs.joinToString(" OR ") { "${MediaStore.MediaColumns.RELATIVE_PATH} = ?" })
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, dirs.map { "$it/" }.toTypedArray())
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
        }
        val columns = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_EXPIRES,
            MediaStore.MediaColumns.RELATIVE_PATH,
        )
        val found = ArrayList<TrashedFile>()
        resolver.query(collection, columns, args, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                val inVideoFolder = isMovie || c.getString(4) == TakeFolder.VIDEO.relativeDir + "/"
                found += TrashedFile(c.getLong(0), isMovie, name, c.getLong(2), c.getLong(3), inVideoFolder)
            }
        }
        return found
    }
}

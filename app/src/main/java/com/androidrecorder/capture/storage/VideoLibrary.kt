package com.androidrecorder.capture.storage

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentUris
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore

/** A published MP4 in Movies/UsbCapture; [id] is its MediaStore id. */
data class VideoFile(val id: Long, val displayName: String, val sizeBytes: Long, val durationMs: Long, val dateAddedSec: Long) {
    val title: String get() = displayName.substringBeforeLast('.')
}

/** One video take: its MP4 and its WAV take, either of which may be missing (deleted, or never saved). */
data class VideoTakeItem(val title: String, val video: VideoFile?, val sound: RecordingSession?) {
    val dateAddedSec: Long get() = maxOf(video?.dateAddedSec ?: 0, sound?.dateAddedSec ?: 0)
    val sizeBytes: Long get() = (video?.sizeBytes ?: 0) + (sound?.sizeBytes ?: 0)

    companion object {
        /** Pairs MP4s and WAV takes by title, newest first. */
        fun join(videos: List<VideoFile>, sounds: List<RecordingSession>): List<VideoTakeItem> {
            val byTitle = sounds.associateBy { it.title }
            val withVideo = videos.map { VideoTakeItem(it.title, it, byTitle[it.title]) }
            val videoTitles = videos.mapTo(HashSet()) { it.title }
            val soundOnly = sounds.filter { it.title !in videoTitles }.map { VideoTakeItem(it.title, null, it) }
            return (withVideo + soundOnly).sortedByDescending { it.dateAddedSec }
        }
    }
}

/**
 * Video takes for the Library: MP4s from [VideoStore.RELATIVE_DIR] joined with WAV takes from
 * [TakeFolder.VIDEO]. Pending MP4s (a mux in progress) are not listed. [load] does I/O.
 */
class VideoLibrary(private val resolver: ContentResolver) {
    private val videos: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val recordings = RecordingRepository(resolver)

    fun videoUri(file: VideoFile): Uri = ContentUris.withAppendedId(videos, file.id)

    fun soundUri(file: RecordingFile): Uri = recordings.uriOf(file)

    /** One system request moving the take's MP4 and every WAV part to the trash; the user confirms it once. */
    fun trashRequest(take: VideoTakeItem): PendingIntent? {
        val uris = listOfNotNull(take.video?.let(::videoUri)) + take.sound?.files.orEmpty().map(::soundUri)
        return if (uris.isEmpty()) null else MediaStore.createTrashRequest(resolver, uris, true)
    }

    fun load(): List<VideoTakeItem> = VideoTakeItem.join(loadVideos(), recordings.load(TakeFolder.VIDEO))

    /** Both collections: a take's MP4 is published after its WAV, and either may be deleted elsewhere. */
    fun observe(onChange: () -> Unit): AutoCloseable {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        resolver.registerContentObserver(videos, true, observer)
        val audio = recordings.observe(onChange)
        return AutoCloseable {
            resolver.unregisterContentObserver(observer)
            audio.close()
        }
    }

    private fun loadVideos(): List<VideoFile> {
        val columns = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATE_ADDED,
        )
        val found = ArrayList<VideoFile>()
        resolver.query(videos, columns, "${MediaStore.Video.Media.RELATIVE_PATH} = ?", arrayOf(VideoStore.RELATIVE_DIR + "/"), null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                found += VideoFile(c.getLong(0), name, c.getLong(2), c.getLong(3), c.getLong(4))
            }
        }
        return found
    }
}

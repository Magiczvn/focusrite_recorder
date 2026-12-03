package com.androidrecorder.capture.storage

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.audio.WavHeaderReader
import com.androidrecorder.capture.audio.WavInfo
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer

/**
 * The app's recordings in MediaStore. Without storage permissions MediaStore only returns items
 * this installation created, and the app may rename those without asking. Trashing goes through
 * [trashRequest], whose system dialog is also the user's confirmation.
 * [load] and [rename] do I/O: call them off the main thread.
 */
class RecordingRepository(private val resolver: ContentResolver) {
    private val collection: Uri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    fun uriOf(file: RecordingFile): Uri = ContentUris.withAppendedId(collection, file.id)

    fun load(): List<RecordingSession> {
        val columns = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val files = ArrayList<RecordingFile>()
        resolver.query(collection, columns, "${MediaStore.Audio.Media.RELATIVE_PATH} = ?", arrayOf(RecordingStore.RELATIVE_DIR + "/"), null)
            ?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val name = cursor.getString(1) ?: continue
                    val file = RecordingFile(id, name, cursor.getLong(2), cursor.getLong(3), info = null)
                    files += file.copy(info = readInfo(uriOf(file)))
                }
            }
        return RecordingSession.group(files)
    }

    /**
     * Renames every file of [session] to [newTitle], keeping the part and track suffixes.
     * Returns the number of files renamed; stops at the first failure and reports it.
     */
    fun rename(session: RecordingSession, newTitle: String): Int {
        val title = sanitizeTitle(newTitle)
        require(title.isNotEmpty()) { "the name is empty" }
        var renamed = 0
        for (file in session.files) {
            val values = ContentValues().apply { put(MediaStore.Audio.Media.DISPLAY_NAME, file.name.withSession(title)) }
            if (resolver.update(uriOf(file), values, null, null) != 1) throw IOException("could not rename ${file.displayName}")
            renamed++
        }
        CaptureLog.line("recordings_renamed", "from" to session.title, "to" to title, "files" to renamed)
        return renamed
    }

    /** A system request to move [session]'s files to the trash; the user confirms it. */
    fun trashRequest(session: RecordingSession): PendingIntent =
        MediaStore.createTrashRequest(resolver, session.files.map(::uriOf), true)

    /** Calls [onChange] on the main thread when MediaStore audio changes; close the result to stop. */
    fun observe(onChange: () -> Unit): AutoCloseable {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        resolver.registerContentObserver(collection, true, observer)
        return AutoCloseable { resolver.unregisterContentObserver(observer) }
    }

    private fun readInfo(uri: Uri): WavInfo? = runCatching {
        resolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).channel.use { channel ->
                val head = ByteBuffer.allocate(WavHeaderReader.PROBE_BYTES)
                while (head.hasRemaining() && channel.read(head) > 0) Unit
                head.flip()
                WavHeaderReader.parse(head, channel.size())
            }
        }
    }.getOrNull()

    companion object {
        /** File-name-safe title: no path separators or characters MediaStore rejects; at most 100 chars. */
        fun sanitizeTitle(raw: String): String =
            raw.trim().replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_").take(100).trimEnd('.', ' ')
    }
}

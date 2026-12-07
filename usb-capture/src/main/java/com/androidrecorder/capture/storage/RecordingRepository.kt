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

    /** The takes in [folder]: the Audio library by default, a video take's WAVs with [TakeFolder.VIDEO]. */
    fun load(folder: TakeFolder = TakeFolder.AUDIO): List<RecordingSession> {
        val columns = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val files = ArrayList<RecordingFile>()
        resolver.query(collection, columns, "${MediaStore.Audio.Media.RELATIVE_PATH} = ?", arrayOf(folder.relativeDir + "/"), null)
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
     * Renames every file of [session] to [newTitle], keeping the part and track suffixes. All or nothing:
     * a name another take already uses is refused (MediaStore would store `name (1).wav` and split the
     * take), and a failure part way renames the files already done back.
     * Returns the number of files renamed, 0 when the name did not change.
     */
    fun rename(session: RecordingSession, newTitle: String): Int {
        val title = sanitizeTitle(newTitle)
        RecordingName.titleProblem(title)?.let { throw IllegalArgumentException(it) }
        if (title == session.title) return 0
        val own = session.files.mapTo(HashSet()) { it.id }
        clashingTitle(listNames().filterKeys { it !in own }.values, title)?.let {
            throw IllegalArgumentException("a recording named \"$it\" already exists")
        }
        val done = ArrayList<RecordingFile>(session.files.size)
        try {
            for (file in session.files) {
                setName(file, file.name.withSession(title))
                done += file
            }
        } catch (e: Exception) {
            val restored = done.asReversed().count { runCatching { setName(it, it.displayName) }.isSuccess }
            CaptureLog.line("recordings_rename_failed", "from" to session.title, "to" to title, "restored" to restored, "of" to done.size)
            val state = if (restored == done.size) "the recording keeps its old name" else "some files kept the new name"
            throw IOException("${e.message ?: e.javaClass.simpleName}; $state", e)
        }
        CaptureLog.line("recordings_renamed", "from" to session.title, "to" to title, "files" to done.size)
        return done.size
    }

    /** Renames one file and reads the name back, because MediaStore may store a different one without failing. */
    private fun setName(file: RecordingFile, name: String) {
        val uri = uriOf(file)
        val values = ContentValues().apply { put(MediaStore.Audio.Media.DISPLAY_NAME, name) }
        if (resolver.update(uri, values, null, null) != 1) throw IOException("could not rename ${file.displayName}")
        val stored = storedName(uri)
        if (stored != name) {
            if (stored != null && stored != file.displayName) {
                val original = ContentValues().apply { put(MediaStore.Audio.Media.DISPLAY_NAME, file.displayName) }
                runCatching { resolver.update(uri, original, null, null) }
            }
            throw IOException("${file.displayName} was stored as ${stored ?: "an unknown name"}")
        }
    }

    private fun storedName(uri: Uri): String? =
        resolver.query(uri, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    /** Display names of the app's files in the recordings folder, by MediaStore id. No header reads. */
    private fun listNames(): Map<Long, String> {
        val names = HashMap<Long, String>()
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME)
        resolver.query(collection, columns, "${MediaStore.Audio.Media.RELATIVE_PATH} = ?", arrayOf(RecordingStore.RELATIVE_DIR + "/"), null)
            ?.use { cursor -> while (cursor.moveToNext()) cursor.getString(1)?.let { names[cursor.getLong(0)] = it } }
        return names
    }

    /** One system request to move every file of [sessions] to the trash; the user confirms it once. */
    fun trashRequest(sessions: List<RecordingSession>): PendingIntent =
        MediaStore.createTrashRequest(resolver, sessions.flatMap { it.files }.map(::uriOf), true)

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

        /** The title of another take that [title] would collide with, or null. Shared storage ignores case. */
        fun clashingTitle(otherNames: Collection<String>, title: String): String? =
            otherNames.map { RecordingName.parse(it).session }.firstOrNull { it.equals(title, ignoreCase = true) }

        /** What is wrong with [raw] as a take name once sanitised, or null; for the name dialogs. */
        fun nameProblem(raw: String): String? = RecordingName.titleProblem(sanitizeTitle(raw))
    }
}

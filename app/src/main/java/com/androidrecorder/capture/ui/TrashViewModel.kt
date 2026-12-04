package com.androidrecorder.capture.ui

import android.app.Application
import android.app.PendingIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.storage.TrashBin
import com.androidrecorder.capture.storage.TrashedTake
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Library's Trash section: the app's takes in the system trash, restored or deleted for good. Main thread only. */
class TrashViewModel(application: Application) : AndroidViewModel(application) {
    private val bin = TrashBin(application.contentResolver)
    private val takes = MutableStateFlow<List<TrashedTake>?>(null)
    private var reloadJob: Job? = null
    private val watch = bin.observe { reload(RELOAD_DEBOUNCE_MS) }

    /** What the system dialog in flight was asked to do, for its result notice. */
    private var pending: Pending? = null

    /** Null until the first load finishes. */
    val items: StateFlow<List<TrashedTake>?> = takes.asStateFlow()
    val notices = Notices()

    init {
        reload()
    }

    override fun onCleared() {
        watch.close()
    }

    fun reload(delayMs: Long = 0) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            delay(delayMs)
            try {
                takes.value = withContext(Dispatchers.IO) { bin.load() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (takes.value == null) takes.value = emptyList()
                notices.show("Could not list the trash: ${e.message}", isError = true)
            }
        }
    }

    fun restoreRequest(take: TrashedTake): PendingIntent? = request(Pending(restore = true, takes = 1)) { bin.restoreRequest(listOf(take)) }

    fun deleteRequest(take: TrashedTake): PendingIntent? = request(Pending(restore = false, takes = 1)) { bin.deleteRequest(listOf(take)) }

    /** Every take in the trash, deleted for good. */
    fun emptyRequest(): PendingIntent? {
        val all = takes.value.orEmpty()
        return request(Pending(restore = false, takes = all.size)) { bin.deleteRequest(all) }
    }

    /** The system dialog's answer; the list follows MediaStore's change notification. */
    fun onResult(confirmed: Boolean) {
        val done = pending ?: return
        pending = null
        CaptureLog.line(if (done.restore) "trash_restore" else "trash_delete", "takes" to done.takes, "confirmed" to confirmed)
        val what = if (done.takes == 1) "the take" else "${done.takes} takes"
        notices.show(
            when {
                !confirmed -> "Nothing was changed."
                done.restore -> "Restored $what to the Library."
                else -> "Deleted $what for good."
            },
        )
        reload()
    }

    private fun request(next: Pending, build: () -> PendingIntent?): PendingIntent? {
        val intent = runCatching(build).getOrElse {
            notices.show("Could not ask the system: ${it.message}", isError = true)
            null
        } ?: return null
        pending = next
        return intent
    }

    private class Pending(val restore: Boolean, val takes: Int)

    private companion object {
        const val RELOAD_DEBOUNCE_MS = 500L
    }
}

package com.androidrecorder.capture.ui

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * One-shot notices from a view model, shown as toasts so they take no room on screen.
 * Conditions that stay true (a route warning, a missing device) remain banners instead.
 * Buffered: notices sent while no screen collects are shown when one does.
 */
class Notices {
    private val channel = Channel<RecorderMessage>(Channel.BUFFERED)
    val events: Flow<RecorderMessage> = channel.receiveAsFlow()

    fun show(text: String, isError: Boolean = false) {
        channel.trySend(RecorderMessage(text, isError))
    }
}

/** Shows [notices] as toasts; errors stay up longer. Collect each [Notices] from exactly one place. */
@Composable
fun NoticeToasts(notices: Notices) {
    val context = LocalContext.current.applicationContext
    LaunchedEffect(notices) {
        notices.events.collect { notice ->
            Toast.makeText(context, notice.text, if (notice.isError) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }
}

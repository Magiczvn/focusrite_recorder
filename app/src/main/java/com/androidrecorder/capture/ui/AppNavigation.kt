package com.androidrecorder.capture.ui

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector

enum class AppScreen(val label: String, val icon: ImageVector) {
    RECORDER("Record", AppIcons.Mic),
    VIDEO("Video", AppIcons.Videocam),
    RECORDINGS("Library", AppIcons.Library),
    DIAGNOSTICS("Diagnostics", AppIcons.Tune),
}

/** Bottom navigation between the screens; each screen is passed in with its own state. */
@Composable
fun AppNavigation(
    recorder: @Composable (Modifier) -> Unit,
    video: @Composable (Modifier) -> Unit,
    recordings: @Composable (Modifier) -> Unit,
    diagnostics: @Composable (Modifier) -> Unit,
) {
    var current by rememberSaveable { mutableStateOf(AppScreen.RECORDER) }
    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                AppScreen.entries.forEach { screen ->
                    NavigationBarItem(
                        selected = current == screen,
                        onClick = { current = screen },
                        icon = { Icon(screen.icon, contentDescription = null) },
                        label = { Text(screen.label) },
                    )
                }
            }
        },
    ) { inner ->
        val content = Modifier.padding(inner).consumeWindowInsets(inner)
        when (current) {
            AppScreen.RECORDER -> recorder(content)
            AppScreen.VIDEO -> video(content)
            AppScreen.RECORDINGS -> recordings(content)
            AppScreen.DIAGNOSTICS -> diagnostics(content)
        }
    }
}

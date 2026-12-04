package com.androidrecorder.capture

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import com.androidrecorder.capture.ui.AppNavigation
import com.androidrecorder.capture.ui.AppTheme
import com.androidrecorder.capture.ui.AutostartRequest
import com.androidrecorder.capture.ui.CameraPermission
import com.androidrecorder.capture.ui.DiagnosticsActions
import com.androidrecorder.capture.ui.DiagnosticsScreen
import com.androidrecorder.capture.ui.DiagnosticsViewModel
import com.androidrecorder.capture.ui.NoticeToasts
import com.androidrecorder.capture.ui.RecorderActions
import com.androidrecorder.capture.ui.RecorderScreen
import com.androidrecorder.capture.ui.RecorderViewModel
import com.androidrecorder.capture.ui.RecordingsActions
import com.androidrecorder.capture.ui.RecordingsScreen
import com.androidrecorder.capture.ui.RecordingsViewModel
import com.androidrecorder.capture.ui.TakeNameDialog
import com.androidrecorder.capture.ui.TrashActions
import com.androidrecorder.capture.ui.TrashState
import com.androidrecorder.capture.ui.TrashViewModel
import com.androidrecorder.capture.ui.VideoLibraryActions
import com.androidrecorder.capture.ui.VideoLibraryState
import com.androidrecorder.capture.ui.VideoLibraryViewModel
import com.androidrecorder.capture.ui.VideoScreen
import com.androidrecorder.capture.ui.VideoViewModel
import com.androidrecorder.capture.storage.RecordingSession

class MainActivity : ComponentActivity() {
    private val viewModel: DiagnosticsViewModel by viewModels()
    private val recorder: RecorderViewModel by viewModels()
    private val recordings: RecordingsViewModel by viewModels()
    private val video: VideoViewModel by viewModels()
    private val videoLibrary: VideoLibraryViewModel by viewModels()
    private val trashBin: TrashViewModel by viewModels()

    private val trashLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            recordings.onTrashResult(result.resultCode == RESULT_OK)
        }
    private val videoTrashLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            videoLibrary.onTrashResult(result.resultCode == RESULT_OK)
        }
    private val trashBinLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            trashBin.onResult(result.resultCode == RESULT_OK)
        }
    private val permissions = RecordPermissionRequester(this) { state ->
        viewModel.setPermissions(state)
        recorder.setPermissions(state)
    }

    private val cameraPermission = mutableStateOf(CameraPermission())
    private val camera = CameraPermissionRequester(this) { cameraPermission.value = it }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val actions = DiagnosticsActions(
            onGrantPermissions = permissions::grant,
            onSelectDevice = viewModel::selectDevice,
            onSelectRate = viewModel::selectRate,
            onSelectSource = viewModel::selectSource,
            onStart = viewModel::start,
            onStop = viewModel::stop,
        )
        val recorderActions = RecorderActions(
            onGrantPermissions = permissions::grant,
            onScreenVisible = recorder::setScreenVisible,
            onReleaseInput = recorder::releaseInput,
            onRecord = recorder::record,
            onStop = recorder::stop,
            onClearClip = recorder::clearClip,
            onSelectInput = recorder::selectInput,
            onSelectOutput = recorder::selectOutput,
            onSelectPartMinutes = recorder::selectPartMinutes,
            onSelectNormalize = recorder::selectNormalize,
            onNameTake = recorder::nameTake,
            onKeepTakeName = recorder::keepTakeName,
        )
        val recordingsActions = RecordingsActions(
            onTogglePlay = recordings::togglePlay,
            onSeek = recordings::seekTo,
            onSelectPlaybackOutput = recordings::selectPlaybackOutput,
            onRename = recordings::rename,
            onShare = ::share,
            onTrash = ::trash,
            onToggleSelect = recordings::toggleSelection,
            onSelectAll = recordings::selectAll,
            onClearSelection = recordings::clearSelection,
            onTrashSelected = ::trashSelected,
            onRetryList = { recordings.reload() },
        )
        val videoLibraryActions = VideoLibraryActions(
            videoUri = videoLibrary::videoUri,
            onOpenVideo = { openVideo(videoLibrary.uriToOpen(it)) },
            onTogglePlay = videoLibrary::togglePlay,
            onSeek = videoLibrary::seekTo,
            onTrash = { take -> launchTrash(videoLibrary.trashRequest(take, video.addingSound.value != null), videoTrashLauncher) },
        )
        val trashActions = TrashActions(
            onRestore = { launchTrash(trashBin.restoreRequest(it), trashBinLauncher) },
            onDelete = { launchTrash(trashBin.deleteRequest(it), trashBinLauncher) },
            onEmpty = { launchTrash(trashBin.emptyRequest(), trashBinLauncher) },
        )
        // A screen timeout would stop the activity, and with it a video take (the camera cannot run in the
        // background). The flag only holds while this window is visible, so it ends when the app leaves the screen.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            AppTheme {
                Surface {
                    NoticeToasts(recorder.notices)
                    NoticeToasts(recordings.notices)
                    NoticeToasts(video.notices)
                    NoticeToasts(videoLibrary.notices)
                    NoticeToasts(trashBin.notices)
                    val pendingName by recorder.pendingName.collectAsState()
                    AppNavigation(
                        recorder = { modifier ->
                            val state by recorder.uiState.collectAsState()
                            val meters by recorder.meters.collectAsState()
                            RecorderScreen(state, meters, recorderActions, modifier)
                        },
                        video = { modifier ->
                            val state by recorder.uiState.collectAsState()
                            val meters by recorder.meters.collectAsState()
                            VideoScreen(video, state, meters, recorderActions, cameraPermission.value, camera::grant, modifier)
                        },
                        recordings = { modifier ->
                            val state by recordings.uiState.collectAsState()
                            val videoTakes by videoLibrary.items.collectAsState()
                            val videoPlayback by videoLibrary.playbackState.collectAsState()
                            val addingSound by video.addingSound.collectAsState()
                            val videoState = VideoLibraryState(videoTakes, videoPlayback, addingSound != null, videoLibraryActions)
                            val trashed by trashBin.items.collectAsState()
                            RecordingsScreen(
                                state,
                                recordingsActions,
                                videoState,
                                TrashState(trashed, trashActions),
                                onSectionChanged = ::stopLibraryPlayback,
                                modifier = modifier,
                            )
                        },
                        diagnostics = { modifier ->
                            val state by viewModel.uiState.collectAsState()
                            DiagnosticsScreen(state, actions, modifier)
                        },
                    )
                    TakeNameDialog(pendingName, recorderActions)
                }
            }
        }
        permissions.refresh()
        camera.refresh()
        // On recreation the launch intent is the same one: do not prompt or autostart a second time.
        if (savedInstanceState == null) {
            if (!permissions.hasRecordAudio()) permissions.request()
            handleAutostart(intent)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAutostart(intent)
    }

    override fun onStart() {
        super.onStart()
        viewModel.setInForeground(true)
    }

    override fun onStop() {
        viewModel.setInForeground(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        permissions.refresh()
        camera.refresh()
    }

    private fun handleAutostart(intent: Intent) {
        when (val request = intent.debugAutostartRequest()) {
            null, AutostartRequest.None -> Unit
            is AutostartRequest.Rejected -> viewModel.reportAutostartRejected(request.reason)
            is AutostartRequest.Valid -> viewModel.autostart(request)
        }
    }

    private fun share(session: RecordingSession) = shareFiles(session.title, recordings.shareUris(session), "audio/x-wav")

    private fun stopLibraryPlayback() {
        recordings.stopPlayback()
        videoLibrary.stopPlayback()
    }

    private fun trash(session: RecordingSession) = launchTrash(recordings.trashRequest(session))

    private fun trashSelected() = launchTrash(recordings.trashSelectedRequest())

    private fun launchTrash(request: PendingIntent?, launcher: ActivityResultLauncher<IntentSenderRequest> = trashLauncher) {
        request ?: return
        launcher.launch(IntentSenderRequest.Builder(request.intentSender).build())
    }
}

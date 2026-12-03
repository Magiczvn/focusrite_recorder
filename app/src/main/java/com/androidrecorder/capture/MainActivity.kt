package com.androidrecorder.capture

import android.app.PendingIntent
import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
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
import com.androidrecorder.capture.ui.VideoScreen
import com.androidrecorder.capture.ui.VideoViewModel
import com.androidrecorder.capture.storage.RecordingSession

class MainActivity : ComponentActivity() {
    private val viewModel: DiagnosticsViewModel by viewModels()
    private val recorder: RecorderViewModel by viewModels()
    private val recordings: RecordingsViewModel by viewModels()
    private val video: VideoViewModel by viewModels()

    private val trashLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            recordings.onTrashResult(result.resultCode == RESULT_OK)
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
            onRecord = recorder::record,
            onStop = recorder::stop,
            onClearClip = recorder::clearClip,
            onSelectOutput = recorder::selectOutput,
            onSelectPartMinutes = recorder::selectPartMinutes,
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
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            AppTheme {
                Surface {
                    NoticeToasts(recorder.notices)
                    NoticeToasts(recordings.notices)
                    NoticeToasts(video.notices)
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
                            VideoScreen(video, state, meters, cameraPermission.value, camera::grant, recorder::clearClip, modifier)
                        },
                        recordings = { modifier ->
                            val state by recordings.uiState.collectAsState()
                            RecordingsScreen(state, recordingsActions, modifier)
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
        // Release builds never read the extras: the activity is exported and they come from any app.
        if (!BuildConfig.DEBUG) return
        // Reopening from Recents replays the original launch intent.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val request = runCatching { intent.toAutostartRequest() }
            .getOrElse { AutostartRequest.Rejected("unreadable extras: ${it.javaClass.simpleName}") }
        when (request) {
            AutostartRequest.None -> Unit
            is AutostartRequest.Rejected -> viewModel.reportAutostartRejected(request.reason)
            is AutostartRequest.Valid -> viewModel.autostart(request)
        }
    }

    private fun Intent.toAutostartRequest(): AutostartRequest = AutostartRequest.parse(
        isDebugBuild = BuildConfig.DEBUG,
        autostart = getBooleanExtra(AutostartRequest.EXTRA_AUTOSTART, false),
        rate = intExtraOrNull(AutostartRequest.EXTRA_RATE),
        source = getStringExtra(AutostartRequest.EXTRA_SOURCE),
        seconds = intExtraOrNull(AutostartRequest.EXTRA_SECONDS),
        deviceId = intExtraOrNull(AutostartRequest.EXTRA_DEVICE_ID),
        encoding = getStringExtra(AutostartRequest.EXTRA_ENCODING),
        layout = getStringExtra(AutostartRequest.EXTRA_LAYOUT),
        output = getStringExtra(AutostartRequest.EXTRA_OUTPUT),
        partMinutes = intExtraOrNull(AutostartRequest.EXTRA_PART_MINUTES),
    )

    private fun Intent.intExtraOrNull(name: String): Int? = if (hasExtra(name)) getIntExtra(name, 0) else null

    /** Read access to these files only, for the app the user picks in the system sheet. */
    private fun share(session: RecordingSession) {
        val uris = recordings.shareUris(session)
        if (uris.isEmpty()) return
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = "audio/x-wav"
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0]) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            clipData = ClipData.newRawUri(session.title, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, session.title))
    }

    private fun trash(session: RecordingSession) = launchTrash(recordings.trashRequest(session))

    private fun trashSelected() = launchTrash(recordings.trashSelectedRequest())

    private fun launchTrash(request: PendingIntent?) {
        request ?: return
        trashLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
    }
}

package com.sudumann.sudu.cut.ui.editor

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.ui.editor.timeline.TimelineActions
import com.sudumann.sudu.cut.ui.editor.timeline.TimelineView
import com.sudumann.sudu.cut.ui.theme.Background

/**
 * The video studio: top bar, preview (about 45%), transport strip, tool sub-panel,
 * timeline (about 40%) and the tool dock.
 */
@OptIn(UnstableApi::class)
@Composable
fun EditorRoute(
    projectId: String,
    onBack: () -> Unit,
) {
    val vm: EditorViewModel = viewModel(key = projectId, factory = EditorViewModel.factory(projectId))
    val state by vm.state.collectAsStateWithLifecycle()
    val positionState = vm.positionMs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is EditorEvent.Message ->
                    snackbarHostState.showSnackbar(context.getString(event.resId, event.arg.orEmpty()))
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        vm.pause()
        vm.saveNow()
    }

    val clipPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        vm.appendVideos(uris.map(Uri::toString))
    }
    val pipPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.addPipPhoto(uri.toString())
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            vm.addMusic(uri.toString())
        }
    }

    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startExport() else vm.onStoragePermissionDenied()
    }
    // Android 8 and 9 need the storage permission to save into the public Movies folder;
    // newer versions save through MediaStore without asking.
    val startExport = {
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else vm.startExport()
    }

    // A render takes a while: do not let the screen sleep (and the app get backgrounded) mid-way.
    val view = LocalView.current
    val exporting = state.export is ExportState.Running
    DisposableEffect(exporting) {
        view.keepScreenOn = exporting
        onDispose { view.keepScreenOn = false }
    }

    BackHandler(enabled = state.isFullscreen || state.activeTool != null) {
        if (state.isFullscreen) vm.toggleFullscreen() else vm.closePanel()
    }

    val actions = remember(vm) {
        TimelineActions(
            onTouchStart = vm::pause,
            onScrubBy = vm::scrubBy,
            onTapClip = vm::selectClip,
            onTapOverlay = vm::selectOverlay,
            onTapAudio = vm::selectAudio,
            onTapEmpty = vm::clearSelection,
            onAddClip = { clipPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
            onClipTrimStart = vm::onTrimStart,
            onClipTrimDrag = vm::onTrimDrag,
            onClipTrimEnd = vm::onTrimEnd,
            onOverlayRange = vm::setOverlayRangeLive,
            onAudioMove = vm::moveAudioLive,
            onLiveEditEnd = vm::commitLive,
        )
    }

    val project = state.project
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        when {
            state.phase == EditorPhase.LOADING -> CircularProgressIndicator(Modifier.align(Alignment.Center))

            state.phase == EditorPhase.NOT_FOUND || project == null -> Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.editor_not_found), color = MaterialTheme.colorScheme.onSurface)
                TextButton(onClick = onBack) { Text(stringResource(R.string.action_back)) }
            }

            else -> Column(Modifier.fillMaxSize()) {
                if (!state.isFullscreen) {
                    EditorTopBar(
                        settings = project.exportSettings,
                        canUndo = state.canUndo,
                        canRedo = state.canRedo,
                        onBack = onBack,
                        onSave = vm::saveAndNotify,
                        onUndo = vm::undo,
                        onRedo = vm::redo,
                        onResolution = vm::setExportResolution,
                        onFps = vm::setExportFps,
                        onExport = vm::openExport,
                    )
                }

                Box(Modifier.weight(if (state.isFullscreen) 1f else 0.44f)) {
                    PreviewCanvas(
                        project = project,
                        player = vm.player.video,
                        positionState = positionState,
                        selection = state.selection,
                        pipBitmaps = vm.pipBitmaps,
                        filmstrip = vm.filmstrip,
                        onOverlayTap = { id -> if (id != null) vm.selectOverlay(id) else vm.clearSelection() },
                        onOverlayTransform = vm::transformOverlayLive,
                        onOverlayTransformEnd = vm::commitLive,
                    )
                }

                TransportBar(
                    positionState = positionState,
                    durationMs = project.durationMs,
                    isPlaying = state.isPlaying,
                    isFullscreen = state.isFullscreen,
                    onTogglePlayback = vm::togglePlayback,
                    onToggleFullscreen = vm::toggleFullscreen,
                )

                if (!state.isFullscreen) {
                    Column(Modifier.weight(0.44f)) {
                        AnimatedVisibility(visible = state.activeTool?.opensPanel == true) {
                            state.activeTool?.let { tool ->
                                ToolPanel(
                                    tool = tool,
                                    state = state,
                                    project = project,
                                    vm = vm,
                                    onPickMusic = { musicPicker.launch(arrayOf("audio/*")) },
                                    onPickPip = { pipPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                )
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            TimelineView(
                                project = project,
                                positionState = positionState,
                                selection = state.selection,
                                filmstrip = vm.filmstrip,
                                waveforms = vm.waveforms,
                                actions = actions,
                            )
                        }
                    }
                    ToolDock(activeTool = state.activeTool, onTool = vm::onToolClicked)
                }
            }
        }

        if (state.isImporting) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        if (state.showExportSheet && project != null) {
            ExportDialog(
                project = project,
                export = state.export,
                onResolution = vm::setExportResolution,
                onFps = vm::setExportFps,
                onMaxSizeMb = vm::setExportMaxSizeMb,
                onStart = startExport,
                onCancelExport = vm::cancelExport,
                onDismiss = vm::dismissExport,
            )
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
    }
}

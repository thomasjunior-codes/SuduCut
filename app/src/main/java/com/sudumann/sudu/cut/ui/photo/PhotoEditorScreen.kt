package com.sudumann.sudu.cut.ui.photo

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.PhotoFilter
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.domain.model.ImageExportSettings
import com.sudumann.sudu.cut.ui.common.ImageExportDialog
import com.sudumann.sudu.cut.ui.common.ImageExportState
import com.sudumann.sudu.cut.ui.editor.EditorEvent
import com.sudumann.sudu.cut.ui.editor.EditorPhase
import com.sudumann.sudu.cut.ui.theme.Background
import com.sudumann.sudu.cut.ui.theme.Coral
import com.sudumann.sudu.cut.ui.theme.SurfaceCard

/** The photo studio: top bar, picture, the active tab's controls and the tab bar. */
@Composable
fun PhotoEditorRoute(
    projectId: String,
    onBack: () -> Unit,
) {
    val vm: PhotoEditorViewModel = viewModel(key = projectId, factory = PhotoEditorViewModel.factory(projectId))
    val state by vm.state.collectAsStateWithLifecycle()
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

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.saveNow() }

    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startExport() else vm.onStoragePermissionDenied()
    }
    // Android 8 and 9 need the storage permission to save into the public Pictures folder;
    // newer versions save through MediaStore without asking.
    val startExport = {
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else vm.startExport()
    }

    val view = LocalView.current
    val exporting = state.export is ImageExportState.Running
    DisposableEffect(exporting) {
        view.keepScreenOn = exporting
        onDispose { view.keepScreenOn = false }
    }

    // Back first closes a selection, then leaves.
    BackHandler(enabled = state.selectedOverlayId != null) { vm.selectOverlay(null) }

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
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.editor_not_found), color = MaterialTheme.colorScheme.onSurface)
                TextButton(onClick = onBack) { Text(stringResource(R.string.action_back)) }
            }

            else -> Column(Modifier.fillMaxSize()) {
                PhotoTopBar(
                    canUndo = state.canUndo,
                    canRedo = state.canRedo,
                    onBack = onBack,
                    onSave = vm::saveAndNotify,
                    onUndo = vm::undo,
                    onRedo = vm::redo,
                    onExport = vm::openExport,
                )

                Box(Modifier.weight(1f)) {
                    if (state.tab == PhotoTab.CROP) {
                        CropView(
                            oriented = vm.orientedBitmap,
                            crop = project.crop,
                            sourceWidth = state.sourceWidth,
                            sourceHeight = state.sourceHeight,
                            onPan = vm::panCropLive,
                            onZoom = vm::zoomCropLive,
                            onGestureEnd = vm::commitLive,
                        )
                    } else {
                        PhotoPreview(
                            bitmap = vm.previewBitmap,
                            overlays = project.overlays,
                            selectedId = state.selectedOverlayId,
                            interactive = state.tab == PhotoTab.TEXT || state.tab == PhotoTab.STICKER,
                            onOverlayTap = vm::selectOverlay,
                            onOverlayTransform = vm::transformOverlayLive,
                            onOverlayTransformEnd = vm::commitLive,
                        )
                    }
                }

                Column(Modifier.fillMaxWidth().background(SurfaceCard)) {
                    PhotoPanel(
                        tab = state.tab,
                        project = project,
                        selectedOverlayId = state.selectedOverlayId,
                        thumbnail = vm.thumbnail,
                        vm = vm,
                    )
                    PhotoTabBar(selected = state.tab, onTab = vm::setTab)
                }
            }
        }

        if (state.showExportSheet && project != null) {
            ImageExportDialog(
                settings = project.export,
                state = state.export,
                edgeChoices = EDGE_CHOICES,
                outputSize = state.exportSize,
                onSettings = { settings: ImageExportSettings -> vm.setExportSettings(settings) },
                onStart = startExport,
                onCancelExport = vm::cancelExport,
                onDismiss = vm::dismissExport,
            )
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
    }
}

/** 0 keeps the picture's own size (up to 4096 px on the long side). */
private val EDGE_CHOICES = listOf(0, 1080, 2048, 4096)

@Composable
private fun PhotoTopBar(
    canUndo: Boolean,
    canRedo: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onExport: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(42.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
            }
            IconButton(onClick = onSave, modifier = Modifier.size(42.dp)) {
                Icon(Icons.Filled.Save, stringResource(R.string.editor_save_draft))
            }
            IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(42.dp)) {
                Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.editor_undo))
            }
            IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(42.dp)) {
                Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.editor_redo))
            }
        }
        Button(onClick = onExport, modifier = Modifier.padding(end = 4.dp)) {
            Text(stringResource(R.string.editor_export))
        }
    }
}

private data class TabSpec(val tab: PhotoTab, val icon: ImageVector, val label: Int)

private val Tabs = listOf(
    TabSpec(PhotoTab.CROP, Icons.Filled.Crop, R.string.photo_tab_crop),
    TabSpec(PhotoTab.FILTER, Icons.Filled.PhotoFilter, R.string.photo_tab_filter),
    TabSpec(PhotoTab.ADJUST, Icons.Filled.Tune, R.string.photo_tab_adjust),
    TabSpec(PhotoTab.EFFECT, Icons.Filled.AutoAwesome, R.string.photo_tab_effect),
    TabSpec(PhotoTab.TEXT, Icons.Filled.TextFields, R.string.photo_tab_text),
    TabSpec(PhotoTab.STICKER, Icons.Filled.EmojiEmotions, R.string.photo_tab_sticker),
    TabSpec(PhotoTab.FRAME, Icons.Filled.PhotoSizeSelectLarge, R.string.photo_tab_frame),
)

@Composable
private fun PhotoTabBar(selected: PhotoTab, onTab: (PhotoTab) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceAround,
    ) {
        Tabs.forEach { spec ->
            val active = spec.tab == selected
            val tint = if (active) Coral else MaterialTheme.colorScheme.onSurfaceVariant
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .clickable { onTab(spec.tab) }
                    .padding(vertical = 6.dp),
            ) {
                Icon(spec.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                Text(stringResource(spec.label), style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
            }
        }
    }
}

package com.sudumann.sudu.cut.ui.collage

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BorderAll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SwapHoriz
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.ui.common.ImageExportDialog
import com.sudumann.sudu.cut.ui.common.ImageExportState
import com.sudumann.sudu.cut.ui.editor.EditorEvent
import com.sudumann.sudu.cut.ui.editor.EditorPhase
import com.sudumann.sudu.cut.ui.theme.AccentTeal
import com.sudumann.sudu.cut.ui.theme.Background
import com.sudumann.sudu.cut.ui.theme.Coral
import com.sudumann.sudu.cut.ui.theme.SurfaceCard

/** The collage studio: top bar, collage, selected-cell actions, the active tab's controls, tab bar. */
@Composable
fun CollageEditorRoute(
    projectId: String,
    onBack: () -> Unit,
) {
    val vm: CollageEditorViewModel = viewModel(key = projectId, factory = CollageEditorViewModel.factory(projectId))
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

    val replacePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) vm.replaceSelected(uri.toString())
    }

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
    BackHandler(enabled = state.selectedIndex != null) { vm.clearSelection() }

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
                CollageTopBar(
                    canUndo = state.canUndo,
                    canRedo = state.canRedo,
                    onBack = onBack,
                    onSave = vm::saveAndNotify,
                    onUndo = vm::undo,
                    onRedo = vm::redo,
                    onExport = vm::openExport,
                )

                Box(Modifier.weight(1f)) {
                    CollageCanvas(
                        project = project,
                        bitmaps = vm.bitmaps,
                        selectedIndex = state.selectedIndex,
                        swapMode = state.swapMode,
                        onTapCell = vm::tapCell,
                        onTransformCell = vm::transformCellLive,
                        onTransformEnd = vm::commitLive,
                    )
                }

                Column(Modifier.fillMaxWidth().background(SurfaceCard)) {
                    CellActions(
                        hasSelection = state.selectedIndex != null,
                        swapMode = state.swapMode,
                        onSwap = vm::toggleSwapMode,
                        onReplace = { replacePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        onReset = vm::resetSelectedCell,
                        onClear = vm::clearSelection,
                    )
                    CollagePanel(tab = state.tab, project = project, vm = vm)
                    CollageTabBar(selected = state.tab, onTab = vm::setTab)
                }
            }
        }

        if (state.showExportSheet && project != null) {
            ImageExportDialog(
                settings = project.export,
                state = state.export,
                edgeChoices = EDGE_CHOICES,
                outputSize = state.exportSize,
                onSettings = vm::setExportSettings,
                onStart = startExport,
                onCancelExport = vm::cancelExport,
                onDismiss = vm::dismissExport,
            )
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
    }
}

private val EDGE_CHOICES = listOf(1080, 2048, 3072, 4096)

@Composable
private fun CollageTopBar(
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

/** What can be done to the selected cell; a hint when nothing is selected. */
@Composable
private fun CellActions(
    hasSelection: Boolean,
    swapMode: Boolean,
    onSwap: () -> Unit,
    onReplace: () -> Unit,
    onReset: () -> Unit,
    onClear: () -> Unit,
) {
    if (!hasSelection) {
        Text(
            stringResource(R.string.collage_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (swapMode) {
            Text(
                stringResource(R.string.collage_swap_hint),
                style = MaterialTheme.typography.bodySmall,
                color = AccentTeal,
                modifier = Modifier.padding(start = 8.dp).weight(1f),
            )
        } else {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                CellAction(Icons.Filled.SwapHoriz, R.string.collage_cell_swap, onSwap)
                CellAction(Icons.Filled.PhotoLibrary, R.string.collage_cell_replace, onReplace)
                CellAction(Icons.Filled.RestartAlt, R.string.collage_cell_reset, onReset)
            }
        }
        IconButton(onClick = if (swapMode) onSwap else onClear) {
            Icon(Icons.Filled.Close, stringResource(R.string.collage_cell_deselect))
        }
    }
}

@Composable
private fun CellAction(icon: ImageVector, label: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(stringResource(label), modifier = Modifier.padding(start = 6.dp))
    }
}

private data class TabSpec(val tab: CollageTab, val icon: ImageVector, val label: Int)

private val Tabs = listOf(
    TabSpec(CollageTab.LAYOUT, Icons.Filled.GridView, R.string.collage_tab_layout),
    TabSpec(CollageTab.RATIO, Icons.Filled.AspectRatio, R.string.collage_tab_ratio),
    TabSpec(CollageTab.SPACING, Icons.Filled.BorderAll, R.string.collage_tab_spacing),
    TabSpec(CollageTab.BACKGROUND, Icons.Filled.FormatColorFill, R.string.collage_tab_background),
)

@Composable
private fun CollageTabBar(selected: CollageTab, onTab: (CollageTab) -> Unit) {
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

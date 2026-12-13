package com.sudumann.sudu.cut.ui.editor

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.sudumann.sudu.cut.domain.model.VideoProject

/** The tools in the bottom dock. SPLIT and DELETE act immediately; the rest open a panel. */
enum class EditorTool {
    CANVAS, MUSIC, STICKER, TEXT, FILTER, PIP, TRIM, SPLIT, DELETE, SPEED, VOLUME, TRANSFORM;

    val opensPanel: Boolean get() = this != SPLIT && this != DELETE
}

/** What the user has tapped on the timeline. */
sealed interface Selection {
    data object None : Selection
    data class Clip(val id: String) : Selection
    data class Overlay(val id: String) : Selection
    data class Audio(val id: String) : Selection
}

enum class EditorPhase { LOADING, READY, NOT_FOUND }

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val progressPercent: Int) : ExportState
    data class Done(val uri: String, val sizeBytes: Long, val fileName: String) : ExportState
    data class Failed(val message: String) : ExportState
}

@Immutable
data class EditorUiState(
    val phase: EditorPhase = EditorPhase.LOADING,
    val project: VideoProject? = null,
    val isPlaying: Boolean = false,
    val selection: Selection = Selection.None,
    val activeTool: EditorTool? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isFullscreen: Boolean = false,
    val isImporting: Boolean = false,
    val showExportSheet: Boolean = false,
    val export: ExportState = ExportState.Idle,
)

sealed interface EditorEvent {
    data class Message(@StringRes val resId: Int, val arg: String? = null) : EditorEvent
}

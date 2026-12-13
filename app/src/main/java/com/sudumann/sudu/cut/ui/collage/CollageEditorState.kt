package com.sudumann.sudu.cut.ui.collage

import androidx.compose.runtime.Immutable
import com.sudumann.sudu.cut.domain.model.CollageProject
import com.sudumann.sudu.cut.ui.common.ImageExportState
import com.sudumann.sudu.cut.ui.editor.EditorPhase

enum class CollageTab { LAYOUT, RATIO, SPACING, BACKGROUND }

@Immutable
data class CollageEditorUiState(
    val phase: EditorPhase = EditorPhase.LOADING,
    val project: CollageProject? = null,
    val tab: CollageTab = CollageTab.LAYOUT,
    /** The cell being edited, or null. */
    val selectedIndex: Int? = null,
    /** The next tap on another cell swaps it with the selected one. */
    val swapMode: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val exportSize: Pair<Int, Int> = Pair(0, 0),
    val showExportSheet: Boolean = false,
    val export: ImageExportState = ImageExportState.Idle,
)

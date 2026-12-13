package com.sudumann.sudu.cut.ui.photo

import androidx.compose.runtime.Immutable
import com.sudumann.sudu.cut.domain.model.PhotoProject
import com.sudumann.sudu.cut.ui.common.ImageExportState
import com.sudumann.sudu.cut.ui.editor.EditorPhase

enum class PhotoTab { CROP, FILTER, ADJUST, EFFECT, TEXT, STICKER, FRAME }

@Immutable
data class PhotoEditorUiState(
    val phase: EditorPhase = EditorPhase.LOADING,
    val project: PhotoProject? = null,
    val tab: PhotoTab = PhotoTab.FILTER,
    val selectedOverlayId: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    /** Size of the picture the editor works on (the preview copy), for the crop maths. */
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    /** Size the export will produce with the current settings; null until known. */
    val exportSize: Pair<Int, Int>? = null,
    val showExportSheet: Boolean = false,
    val export: ImageExportState = ImageExportState.Idle,
)

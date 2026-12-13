package com.sudumann.sudu.cut.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class CollageProject(
    val id: String,
    val title: String,
    /** One entry per cell, in cell order (2..9). Swapping two cells swaps two entries. */
    val photos: List<CollagePhoto>,
    val layoutId: String = "",
    val ratio: CollageRatio = CollageRatio.SQUARE,
    /** Margin around the whole collage, as a fraction of the canvas short side. */
    val border: Float = 0.02f,
    /** Gap between cells, as a fraction of the canvas short side. */
    val spacing: Float = 0.015f,
    /** Corner radius of every cell, as a fraction of the canvas short side. */
    val cornerRadius: Float = 0.02f,
    val backgroundArgb: Long = 0xFFFFFFFFL,
    val updatedAt: Long,
    val export: ImageExportSettings = ImageExportSettings(maxEdgePx = 3072),
) {
    companion object {
        const val MIN_PHOTOS = 2
        const val MAX_PHOTOS = 9
        const val MAX_BORDER = 0.10f
        const val MAX_SPACING = 0.06f
        const val MAX_CORNER_RADIUS = 0.15f
    }
}

/** A picture in a cell, with the pan and zoom the user gave it. */
@Serializable
data class CollagePhoto(
    val id: String,
    val uri: String,
    /** 1 fills the cell exactly (cover); larger zooms in. */
    val zoom: Float = 1f,
    /** -1..1: how far the picture is slid, as a share of the room it has to move. */
    val panX: Float = 0f,
    val panY: Float = 0f,
)

@Serializable
enum class CollageRatio(val label: String, val widthOverHeight: Float) {
    SQUARE("1:1", 1f),
    RATIO_4_5("4:5", 4f / 5f),
    RATIO_3_4("3:4", 3f / 4f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_3_2("3:2", 3f / 2f),
}

package com.sudumann.sudu.cut.domain.model

import kotlinx.serialization.Serializable

/*
 * Photo and collage projects. Like VideoProject they are immutable data classes serialized to
 * one JSON string in Room, so the editors' undo history is a list of earlier snapshots and a
 * new field only needs a default value to keep old drafts loading.
 *
 * Sizes are stored as fractions (of the photo's short side, or of the canvas), never pixels, so
 * the preview and a 4000 px export agree.
 */

@Serializable
data class PhotoProject(
    val id: String,
    val title: String,
    val sourceUri: String,
    val crop: CropState = CropState(),
    val filterId: String? = null,
    val adjust: PhotoAdjust = PhotoAdjust(),
    val effect: PhotoEffect = PhotoEffect.NONE,
    /** 0..1: how strongly [effect] shows. */
    val effectStrength: Float = 0.6f,
    val frame: PhotoFrame = PhotoFrame(),
    /** Text and stickers (PIP is not offered for photos). Times are unused. */
    val overlays: List<OverlayItem> = emptyList(),
    val updatedAt: Long,
    val export: ImageExportSettings = ImageExportSettings(),
)

/**
 * Where the photo is cut. The photo is first rotated by [rotation] and flipped (as seen on
 * screen), then a window of shape [ratio] is placed on it: [zoom] 1 is the largest such window,
 * larger values zoom in, and ([centerX], [centerY]) is the window's centre as a 0..1 position
 * in the rotated photo.
 */
@Serializable
data class CropState(
    val ratio: CropRatio = CropRatio.ORIGINAL,
    /** Clockwise degrees: 0, 90, 180 or 270. */
    val rotation: Int = 0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val zoom: Float = 1f,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
)

@Serializable
enum class CropRatio(val label: String, val widthOverHeight: Float?) {
    ORIGINAL("Original", null),
    SQUARE("1:1", 1f),
    RATIO_4_5("4:5", 4f / 5f),
    RATIO_3_4("3:4", 3f / 4f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_3_2("3:2", 3f / 2f),
}

/** Every value is -1..1 with 0 meaning "unchanged", except [vignette] which is 0..1. */
@Serializable
data class PhotoAdjust(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val warmth: Float = 0f,
    val saturation: Float = 0f,
    val vignette: Float = 0f,
) {
    val isNeutral: Boolean
        get() = brightness == 0f && contrast == 0f && warmth == 0f && saturation == 0f && vignette == 0f
}

@Serializable
enum class PhotoEffect { NONE, GRAIN, GLOW, MATTE, LIGHT_LEAK, PIXELATE }

@Serializable
data class PhotoFrame(
    val style: FrameStyle = FrameStyle.NONE,
    val colorArgb: Long = 0xFFFFFFFFL,
    /** Border width as a fraction of the photo's short side. */
    val thickness: Float = 0.04f,
)

@Serializable
enum class FrameStyle { NONE, SOLID, POLAROID, ROUNDED }

@Serializable
enum class ImageFormat(val label: String, val extension: String, val mimeType: String, val isLossy: Boolean) {
    JPEG("JPEG", "jpg", "image/jpeg", true),
    WEBP("WebP", "webp", "image/webp", true),
    PNG("PNG", "png", "image/png", false),
}

/** How a finished picture is saved. */
@Serializable
data class ImageExportSettings(
    val format: ImageFormat = ImageFormat.JPEG,
    /** 1..100. Ignored for PNG. When a size limit is set, this is the best quality to try. */
    val quality: Int = 92,
    /** Longest side of the saved picture in pixels. 0 = as large as the source allows. */
    val maxEdgePx: Int = 0,
    /** 0 = no limit; otherwise the picture is compressed to at most this many kilobytes. */
    val maxSizeKb: Int = 0,
)

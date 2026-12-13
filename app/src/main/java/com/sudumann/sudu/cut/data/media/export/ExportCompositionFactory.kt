package com.sudumann.sudu.cut.data.media.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.SpeedParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.DefaultGainProvider
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.GaussianBlurWithFrameOverlaid
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.sudumann.sudu.cut.data.media.effects.ClipEffects
import com.sudumann.sudu.cut.data.media.overlay.OverlayPainter
import com.sudumann.sudu.cut.domain.editor.TimelineMath
import com.sudumann.sudu.cut.domain.export.ExportMath
import com.sudumann.sudu.cut.domain.export.ExportPlan
import com.sudumann.sudu.cut.domain.export.PixelRect
import com.sudumann.sudu.cut.domain.export.PixelSize
import com.sudumann.sudu.cut.domain.model.AudioClip
import com.sudumann.sudu.cut.domain.model.BackgroundStyle
import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.domain.model.VideoClip
import com.sudumann.sudu.cut.domain.model.VideoProject

/** The Media3 [Composition] for a project, plus the numbers the encoder is set up with. */
class BuiltComposition(val composition: Composition, val plan: ExportPlan)

/**
 * Turns a [VideoProject] into a Media3 [Composition].
 *
 * Layout of the result:
 *  - Sequence 1 (primary): the video clips back to back, each with its own rotation / flip /
 *    filter ([ClipEffects], the same function the live preview uses), speed and volume. When the
 *    background is a blur, each clip also gets a blurred copy of itself behind it.
 *  - One audio-only sequence per music clip, offset by a gap, with volume and fades.
 *  - Composition-level effects: scale to the exact output size, then one full-frame overlay that
 *    carries the solid-colour bars and the text / sticker / photo overlays, then a frame-rate cap.
 *
 * Nothing here runs a codec; it only describes the job. That makes it cheap to build again when
 * the user changes a setting.
 */
@OptIn(UnstableApi::class, ExperimentalApi::class)
class ExportCompositionFactory {

    fun build(project: VideoProject, pipBitmaps: Map<String, Bitmap>): BuiltComposition {
        val clips = project.tracks.video
        require(clips.isNotEmpty()) { "Nothing to export" }

        val plan = ExportMath.plan(project)
        val output = PixelSize(plan.width, plan.height)
        val canvasAspect = ExportMath.canvasAspect(project)
        val background = project.backgroundStyle

        val videoItems = clips.map { clip -> videoItem(clip, canvasAspect, output, background) }
        // Asking for both track types makes Media3 generate silence for any clip without sound
        // (a screen recording, say), so every clip joins one continuous audio track.
        val videoSequence = EditedMediaItemSequence.withAudioAndVideoFrom(videoItems)

        val sequences = mutableListOf(videoSequence)
        sequences += musicSequences(project)

        val compositionEffects = mutableListOf<Effect>()
        compositionEffects += Presentation.createForWidthAndHeight(
            output.width,
            output.height,
            Presentation.LAYOUT_SCALE_TO_FIT,
        )
        overlayEffect(project, canvasAspect, output, pipBitmaps)?.let { compositionEffects += it }
        compositionEffects += FrameDropEffect.createDefaultFrameDropEffect(plan.fps.toFloat())

        val composition = Composition.Builder(sequences)
            .setEffects(Effects(emptyList(), compositionEffects))
            // Blur, overlays and filters are written for SDR; tone-map HDR clips down to it.
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()
        return BuiltComposition(composition, plan)
    }

    // ---------------------------------------------------------------- video clips

    private fun videoItem(
        clip: VideoClip,
        canvasAspect: Float,
        output: PixelSize,
        background: BackgroundStyle,
    ): EditedMediaItem {
        val mediaItem = MediaItem.Builder()
            .setUri(clip.uri)
            .setClippingConfiguration(clipping(clip.sourceStartMs, clip.sourceEndMs, clip.totalDurationMs))
            .build()

        val videoEffects = ClipEffects.forClip(clip).toMutableList()
        if (background is BackgroundStyle.Blur) {
            ExportMath.blurPlan(clip.displayAspect, canvasAspect, output)?.let { plan ->
                // Bring the sharp frame to output scale first, then let the effect add the blurred
                // fill around it. The result is (about) the output size.
                videoEffects += Presentation.createForWidthAndHeight(
                    plan.prescale.width,
                    plan.prescale.height,
                    Presentation.LAYOUT_SCALE_TO_FIT,
                )
                videoEffects += GaussianBlurWithFrameOverlaid(
                    ExportMath.blurSigma(output, background.intensity),
                    plan.scaleSharpX,
                    plan.scaleSharpY,
                )
            }
        }

        val builder = EditedMediaItem.Builder(mediaItem)
            .setEffects(Effects(volumeProcessors(clip.volume), videoEffects))
        if (clip.speed != 1f) {
            // Keep the pitch where it was, like the preview does.
            builder.setSpeed(SpeedParameters(ConstantSpeed(clip.speed), true))
        }
        return builder.build()
    }

    private fun volumeProcessors(volume: Float): List<AudioProcessor> {
        // GainProcessor can only attenuate: its range is 0..1.
        val level = volume.coerceIn(0f, 1f)
        if (level >= 0.999f) return emptyList()
        return listOf(GainProcessor(DefaultGainProvider.Builder(level).build()))
    }

    // ---------------------------------------------------------------- music

    private fun musicSequences(project: VideoProject): List<EditedMediaItemSequence> {
        val projectDuration = project.durationMs
        return project.tracks.audio.mapNotNull { audio -> musicSequence(audio, projectDuration) }
    }

    private fun musicSequence(audio: AudioClip, projectDurationMs: Long): EditedMediaItemSequence? {
        if (audio.startTimeOnTimelineMs >= projectDurationMs) return null
        val usableMs = minOf(audio.durationMs, projectDurationMs - audio.startTimeOnTimelineMs)
        if (usableMs < MIN_MUSIC_MS) return null

        val mediaItem = MediaItem.Builder()
            .setUri(audio.uri)
            .setClippingConfiguration(
                clipping(audio.trimStartMs, audio.trimStartMs + usableMs, audio.totalDurationMs),
            )
            .build()

        val volume = audio.volume.coerceIn(0f, 1f)
        val gain = DefaultGainProvider.Builder(volume)
        val fadeInUs = minOf(audio.fadeInMs, usableMs / 2) * 1000L
        if (fadeInUs > 1L) {
            gain.addFadeAt(0L, fadeInUs) { index, duration -> volume * index.toFloat() / duration }
        }
        // A fade-out only makes sense at the real end of the music, not where the video cuts it.
        val untruncated = usableMs == audio.durationMs
        val fadeOutUs = minOf(audio.fadeOutMs, usableMs / 2) * 1000L
        if (untruncated && fadeOutUs > 1L) {
            gain.addFadeAt(usableMs * 1000L - fadeOutUs, fadeOutUs) { index, duration ->
                volume * (duration - index).toFloat() / duration
            }
        }

        val item = EditedMediaItem.Builder(mediaItem)
            .setRemoveVideo(true)
            .setEffects(Effects(listOf(GainProcessor(gain.build())), emptyList()))
            .build()

        val sequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        if (audio.startTimeOnTimelineMs > 0L) sequence.addGap(audio.startTimeOnTimelineMs * 1000L)
        sequence.addItem(item)
        return sequence.build()
    }

    // ---------------------------------------------------------------- overlays and solid bars

    private fun overlayEffect(
        project: VideoProject,
        canvasAspect: Float,
        output: PixelSize,
        pipBitmaps: Map<String, Bitmap>,
    ): OverlayEffect? {
        val clips = project.tracks.video
        val solid = project.backgroundStyle as? BackgroundStyle.Solid
        val holes: List<PixelRect?> = clips.map { clip ->
            if (solid == null) null else ExportMath.solidHole(clip.displayAspect, canvasAspect, output)
        }
        val needsBars = holes.any { it != null }
        if (project.overlays.isEmpty() && !needsBars) return null

        val overlay = FullFrameOverlay(
            size = output,
            items = project.overlays,
            pipBitmaps = pipBitmaps,
            solidColor = solid?.colorArgb?.toInt(),
            clipStartsMs = TimelineMath.clipStarts(clips),
            holes = holes,
        )
        return OverlayEffect(listOf<TextureOverlay>(overlay))
    }

    /**
     * A trim range for Media3. When the range runs to (or within a hair of) the end of the file,
     * no end is given and Media3 stops at the real end. The length kept in the project came from
     * a different reader than Media3's, and an end past Media3's own measure is rejected.
     */
    private fun clipping(startMs: Long, endMs: Long, totalMs: Long): MediaItem.ClippingConfiguration {
        val builder = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs)
        val runsToEnd = totalMs > 0L && endMs >= totalMs - END_SLACK_MS
        if (!runsToEnd) builder.setEndPositionMs(endMs)
        return builder.build()
    }

    private companion object {
        const val MIN_MUSIC_MS = 50L
        const val END_SLACK_MS = 100L
    }
}

/** A constant playback speed for [androidx.media3.transformer.EditedMediaItem.Builder.setSpeed]. */
@OptIn(UnstableApi::class)
private class ConstantSpeed(private val speed: Float) : SpeedProvider {
    override fun getSpeed(timeUs: Long): Float = speed
    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
}

/**
 * One bitmap the size of the output frame, laid over every frame. It holds the solid-colour bars
 * (a fill with a clear hole where the clip shows) and whichever text, stickers and photos are
 * visible at that moment.
 *
 * The bitmap is only repainted when what it shows changes (a new clip starts, or an overlay
 * appears or disappears), so most frames cost nothing beyond the GPU blend.
 */
@OptIn(UnstableApi::class)
private class FullFrameOverlay(
    private val size: PixelSize,
    private val items: List<OverlayItem>,
    private val pipBitmaps: Map<String, Bitmap>,
    private val solidColor: Int?,
    private val clipStartsMs: List<Long>,
    private val holes: List<PixelRect?>,
) : BitmapOverlay() {

    private val bitmap: Bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private val painter = OverlayPainter()
    private val clearPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }

    private var paintedClip = NOT_PAINTED
    private var paintedIds: List<String>? = null

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val timeMs = presentationTimeUs / 1000L
        val clipIndex = if (solidColor != null) clipIndexAt(timeMs) else -1
        val visible = items.filter { it.isVisibleAt(timeMs) }
        val ids = visible.map { it.id }
        if (clipIndex != paintedClip || ids != paintedIds) {
            repaint(clipIndex, visible)
            paintedClip = clipIndex
            paintedIds = ids
        }
        return bitmap
    }

    private fun clipIndexAt(timeMs: Long): Int {
        var index = 0
        for (i in clipStartsMs.indices) {
            if (clipStartsMs[i] <= timeMs) index = i else break
        }
        return index
    }

    private fun repaint(clipIndex: Int, visible: List<OverlayItem>) {
        bitmap.eraseColor(Color.TRANSPARENT)
        val hole = holes.getOrNull(clipIndex)
        if (solidColor != null && hole != null) {
            canvas.drawColor(solidColor)
            canvas.drawRect(
                hole.left.toFloat(),
                hole.top.toFloat(),
                hole.right.toFloat(),
                hole.bottom.toFloat(),
                clearPaint,
            )
        }
        val width = size.width.toFloat()
        val height = size.height.toFloat()
        for (item in visible) {
            painter.draw(canvas, width, height, item) { uri -> pipBitmaps[uri] }
        }
    }

    private companion object {
        const val NOT_PAINTED = -2
    }
}

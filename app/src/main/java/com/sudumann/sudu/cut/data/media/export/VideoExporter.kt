package com.sudumann.sudu.cut.data.media.export

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecInfo
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.sudumann.sudu.cut.domain.export.ExportMath
import com.sudumann.sudu.cut.domain.export.ExportPlan
import com.sudumann.sudu.cut.domain.model.VideoProject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface ExportOutcome {
    data class Success(val media: SavedMedia) : ExportOutcome
    data class Failure(val message: String) : ExportOutcome
}

/**
 * Renders a [VideoProject] to an MP4 in the gallery.
 *
 * Call [export] from the main thread (Media3's Transformer insists on one application thread);
 * it suspends until the file is saved. Cancelling the calling coroutine cancels the render and
 * deletes the partial file.
 */
@OptIn(UnstableApi::class)
class VideoExporter(
    private val context: Context,
    private val saver: MediaStoreSaver,
) {

    private val factory = ExportCompositionFactory()

    suspend fun export(
        project: VideoProject,
        pipBitmaps: Map<String, Bitmap>,
        onProgress: (percent: Int) -> Unit,
    ): ExportOutcome {
        val built = try {
            factory.build(project, pipBitmaps)
        } catch (failure: Exception) {
            return ExportOutcome.Failure(failure.message ?: failure.javaClass.simpleName)
        }

        val directory = File(context.cacheDir, "exports").apply { mkdirs() }
        val temporary = File(directory, "export-${System.currentTimeMillis()}.mp4")
        try {
            val renderFailure = render(built.composition, built.plan, temporary, onProgress)
            if (renderFailure != null) return ExportOutcome.Failure(renderFailure)
            onProgress(PROGRESS_SAVING)
            val saved = saver.save(temporary, newFileName(), "video/mp4", MediaKind.VIDEO)
            return ExportOutcome.Success(saved)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return ExportOutcome.Failure(failure.message ?: failure.javaClass.simpleName)
        } finally {
            temporary.delete()
        }
    }

    /** Runs the Transformer. Returns null on success or a message on failure. */
    private suspend fun render(
        composition: Composition,
        plan: ExportPlan,
        target: File,
        onProgress: (Int) -> Unit,
    ): String? = coroutineScope {
        val result = CompletableDeferred<ExportException?>()
        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                result.complete(null)
            }

            override fun onError(
                composition: Composition,
                exportResult: ExportResult,
                exportException: ExportException,
            ) {
                result.complete(exportException)
            }
        }
        val transformer = buildTransformer(plan, listener)
        transformer.start(composition, target.absolutePath)

        val poller = launch {
            val holder = ProgressHolder()
            while (isActive) {
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress(holder.progress.coerceIn(0, PROGRESS_RENDER_MAX))
                }
                delay(PROGRESS_POLL_MS)
            }
        }
        try {
            val failure = result.await()
            failure?.let { "${it.errorCodeName}: ${it.message ?: ""}".trim() }
        } catch (cancelled: CancellationException) {
            transformer.cancel()
            throw cancelled
        } finally {
            poller.cancel()
        }
    }

    private fun buildTransformer(plan: ExportPlan, listener: Transformer.Listener): Transformer {
        val videoSettings = VideoEncoderSettings.Builder()
            .setBitrate(plan.videoBitrate)
            // A size limit wants a steady rate; otherwise let the encoder spend bits where needed.
            .setBitrateMode(
                if (plan.limitedBySize) {
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR
                } else {
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                },
            )
            .build()
        val audioSettings = AudioEncoderSettings.Builder()
            .setBitrate(ExportMath.AUDIO_BITRATE)
            .build()
        val encoders = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(videoSettings)
            .setRequestedAudioEncoderSettings(audioSettings)
            // If a phone cannot do 4K H.264 or CBR, step down instead of failing.
            .setEnableFallback(true)
            .build()
        return Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoders)
            .addListener(listener)
            .build()
    }

    private fun newFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "SuduCut_$stamp.mp4"
    }

    private companion object {
        const val PROGRESS_POLL_MS = 200L

        /** Rendering fills 0..99; the last percent is the copy into the gallery. */
        const val PROGRESS_RENDER_MAX = 99
        const val PROGRESS_SAVING = 99
    }
}

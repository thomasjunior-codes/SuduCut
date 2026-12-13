package com.sudumann.sudu.cut.data.media.export

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import com.sudumann.sudu.cut.domain.export.ImageCompressor
import com.sudumann.sudu.cut.domain.model.ImageExportSettings
import com.sudumann.sudu.cut.domain.model.ImageFormat
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

sealed interface ImageOutcome {
    data class Success(
        val media: SavedMedia,
        val width: Int,
        val height: Int,
        val quality: Int,
        /** The picture was shrunk to fit the size limit by this factor; 1 = not shrunk. */
        val scale: Float,
        /** False if a size limit was set and could not be met. */
        val fitsLimit: Boolean,
    ) : ImageOutcome

    data class Failure(val message: String) : ImageOutcome
}

/** Encodes a finished bitmap (optionally squeezed under a size limit) and saves it to the gallery. */
class ImageExporter(
    private val context: Context,
    private val saver: MediaStoreSaver,
) {

    suspend fun export(bitmap: Bitmap, settings: ImageExportSettings): ImageOutcome {
        val directory = File(context.cacheDir, "exports").apply { mkdirs() }
        val temporary = File(directory, "image-${System.currentTimeMillis()}.${settings.format.extension}")
        try {
            val encoded = withContext(Dispatchers.Default) { encode(bitmap, settings) }
            temporary.writeBytes(encoded.bytes)
            val saved = saver.save(temporary, newFileName(settings.format), settings.format.mimeType, MediaKind.IMAGE)
            val scale = encoded.scale
            return ImageOutcome.Success(
                media = saved,
                width = max(1, (bitmap.width * scale).roundToInt()),
                height = max(1, (bitmap.height * scale).roundToInt()),
                quality = encoded.quality,
                scale = scale,
                fitsLimit = encoded.fitsLimit,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return ImageOutcome.Failure(failure.message ?: failure.javaClass.simpleName)
        } catch (outOfMemory: OutOfMemoryError) {
            return ImageOutcome.Failure("Not enough memory for this size. Try a smaller size.")
        } finally {
            temporary.delete()
        }
    }

    private suspend fun encode(
        bitmap: Bitmap,
        settings: ImageExportSettings,
    ): com.sudumann.sudu.cut.domain.export.EncodedImage {
        val format = settings.format
        val quality = settings.quality.coerceIn(1, 100)
        val maxBytes = settings.maxSizeKb.toLong() * 1024L
        val context = currentCoroutineContext()

        if (maxBytes <= 0L) {
            return com.sudumann.sudu.cut.domain.export.EncodedImage(
                bytes = compress(bitmap, format, quality),
                quality = quality,
                scale = 1f,
                fitsLimit = true,
            )
        }

        // Every encode in the size search shrinks from the same original; keep the last
        // shrunk copy so repeated tries at one scale do not scale again.
        var cachedScale = -1f
        var cached: Bitmap? = null
        try {
            return ImageCompressor.compressToSize(
                maxBytes = maxBytes,
                startQuality = quality,
                lossy = format.isLossy,
            ) { q, scale ->
                context.ensureActive()
                val source = if (scale >= 0.999f) {
                    bitmap
                } else {
                    if (scale != cachedScale) {
                        cached?.recycle()
                        cached = Bitmap.createScaledBitmap(
                            bitmap,
                            max(1, (bitmap.width * scale).roundToInt()),
                            max(1, (bitmap.height * scale).roundToInt()),
                            true,
                        )
                        cachedScale = scale
                    }
                    cached!!
                }
                compress(source, format, q)
            }
        } finally {
            cached?.recycle()
        }
    }

    private fun compress(bitmap: Bitmap, format: ImageFormat, quality: Int): ByteArray {
        val output = ByteArrayOutputStream(max(32 * 1024, bitmap.byteCount / 8))
        val androidFormat = when (format) {
            ImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
            ImageFormat.PNG -> Bitmap.CompressFormat.PNG
            ImageFormat.WEBP ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
                else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        }
        check(bitmap.compress(androidFormat, quality, output)) { "The picture could not be encoded" }
        return output.toByteArray()
    }

    private fun newFileName(format: ImageFormat): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "SuduCut_$stamp.${format.extension}"
    }
}

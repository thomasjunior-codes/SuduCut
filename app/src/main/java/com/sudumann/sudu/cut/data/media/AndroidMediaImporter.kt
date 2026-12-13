package com.sudumann.sudu.cut.data.media

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.sudumann.sudu.cut.domain.model.AudioInfo
import com.sudumann.sudu.cut.domain.model.MediaInfo
import com.sudumann.sudu.cut.domain.repository.MediaImporter
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidMediaImporter(
    context: Context,
    private val thumbnailDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : MediaImporter {

    private val appContext = context.applicationContext
    private val resolver: ContentResolver get() = appContext.contentResolver

    override suspend fun probe(uri: String): MediaInfo? = withContext(ioDispatcher) {
        val parsed = Uri.parse(uri)
        persistReadAccess(parsed)
        try {
            val mime = resolver.getType(parsed).orEmpty()
            when {
                mime.startsWith("video/") -> probeVideo(parsed)
                mime.startsWith("image/") -> probeImage(parsed)
                else -> null
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }
    }

    override suspend fun probeAudio(uri: String): AudioInfo? = withContext(ioDispatcher) {
        val parsed = Uri.parse(uri)
        persistReadAccess(parsed)
        try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(appContext, parsed)
                val durationMs = retriever.metadataLong(MediaMetadataRetriever.METADATA_KEY_DURATION)
                if (durationMs <= 0L) null else AudioInfo(uri, displayName(parsed), durationMs)
            } finally {
                retriever.release()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }
    }

    private fun displayName(uri: Uri): String {
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        return (name ?: uri.lastPathSegment ?: "Audio").substringBeforeLast('.')
    }

    override suspend fun createThumbnail(uri: String, isVideo: Boolean, fileName: String): String? =
        withContext(ioDispatcher) {
            val parsed = Uri.parse(uri)
            try {
                val source = (if (isVideo) decodeVideoFrame(parsed) else decodeImage(parsed))
                    ?: return@withContext null
                val scaled = source.scaleToMaxEdge(THUMBNAIL_MAX_EDGE)

                thumbnailDir.mkdirs()
                val file = File(thumbnailDir, "$fileName.jpg")
                file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }

                if (scaled !== source) source.recycle()
                scaled.recycle()
                file.absolutePath
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                null
            }
        }

    /**
     * Photo Picker grants are temporary by default. Asking for a persistable grant keeps
     * drafts openable after a restart where the provider allows it; if it does not, the
     * editor will have to ask the user to relink the media (handled in a later phase).
     */
    private fun persistReadAccess(uri: Uri) {
        try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (ignored: SecurityException) {
            // Provider did not offer a persistable grant.
        } catch (ignored: UnsupportedOperationException) {
            // Not a document-style URI.
        }
    }

    private fun probeVideo(uri: Uri): MediaInfo {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(appContext, uri)
            val durationMs = retriever.metadataLong(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val width = retriever.metadataInt(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val height = retriever.metadataInt(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val rotation = retriever.metadataInt(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            val swapped = rotation == 90 || rotation == 270
            return MediaInfo(
                uri = uri.toString(),
                isVideo = true,
                durationMs = durationMs,
                width = if (swapped) height else width,
                height = if (swapped) width else height,
            )
        } finally {
            retriever.release()
        }
    }

    private fun probeImage(uri: Uri): MediaInfo? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val orientation = resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        val swapped = orientation in SWAPPING_ORIENTATIONS

        return MediaInfo(
            uri = uri.toString(),
            isVideo = false,
            durationMs = 0L,
            width = if (swapped) bounds.outHeight else bounds.outWidth,
            height = if (swapped) bounds.outWidth else bounds.outHeight,
        )
    }

    private fun decodeVideoFrame(uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(appContext, uri)
            val durationMs = retriever.metadataLong(MediaMetadataRetriever.METADATA_KEY_DURATION)
            // Skip the first second on longer clips, where the opening frame is often black.
            val frameTimeUs = if (durationMs > 2_000L) 1_000_000L else 0L
            return retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            retriever.release()
        }
    }

    private fun decodeImage(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sampleSize * 2) >= THUMBNAIL_MAX_EDGE) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun Bitmap.scaleToMaxEdge(maxEdge: Int): Bitmap {
        val longest = max(width, height)
        if (longest <= maxEdge) return this
        val factor = maxEdge.toFloat() / longest
        return Bitmap.createScaledBitmap(
            this,
            (width * factor).roundToInt().coerceAtLeast(1),
            (height * factor).roundToInt().coerceAtLeast(1),
            true,
        )
    }

    private fun MediaMetadataRetriever.metadataLong(key: Int): Long =
        extractMetadata(key)?.toLongOrNull() ?: 0L

    private fun MediaMetadataRetriever.metadataInt(key: Int): Int =
        extractMetadata(key)?.toIntOrNull() ?: 0

    private companion object {
        const val THUMBNAIL_MAX_EDGE = 480
        const val JPEG_QUALITY = 85

        val SWAPPING_ORIENTATIONS = setOf(
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE,
        )
    }
}

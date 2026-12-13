package com.sudumann.sudu.cut.data.media.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import kotlin.math.max

/**
 * Decodes pictures for the photo and collage editors: upright (the camera's rotation tag is
 * applied), software-backed so they can be drawn on any canvas, and shrunk so the longest side
 * is at most the requested size. Returns null if the file cannot be read or does not fit in memory.
 */
class PhotoBitmapLoader(private val context: Context) {

    fun decode(uriString: String, maxEdgePx: Int): Bitmap? =
        try {
            val uri = Uri.parse(uriString)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) decodeWithImageDecoder(uri, maxEdgePx)
            else decodeWithBitmapFactory(uri, maxEdgePx)
        } catch (error: Exception) {
            null
        } catch (error: OutOfMemoryError) {
            null
        }

    /**
     * The picture's size as it will look upright, scaled down the same way [decode] would for
     * [maxEdgePx]. Reads only the header, so it is cheap; null if the file cannot be read.
     */
    fun uprightSize(uriString: String, maxEdgePx: Int): Pair<Int, Int>? =
        try {
            val uri = Uri.parse(uriString)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val orientation = context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
            val turned = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                orientation == ExifInterface.ORIENTATION_TRANSVERSE
            var width = if (turned) bounds.outHeight else bounds.outWidth
            var height = if (turned) bounds.outWidth else bounds.outHeight
            if (width <= 0 || height <= 0) {
                null
            } else {
                val longest = max(width, height)
                if (longest > maxEdgePx) {
                    val scale = maxEdgePx.toFloat() / longest
                    width = (width * scale).toInt().coerceAtLeast(1)
                    height = (height * scale).toInt().coerceAtLeast(1)
                }
                Pair(width, height)
            }
        } catch (error: Exception) {
            null
        }

    private fun decodeWithImageDecoder(uri: Uri, maxEdgePx: Int): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val longest = max(info.size.width, info.size.height)
            if (longest > maxEdgePx) {
                val scale = maxEdgePx.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun decodeWithBitmapFactory(uri: Uri, maxEdgePx: Int): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdgePx) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: return null

        val orientation = resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        val matrix = matrixFor(orientation)
        val upright = if (matrix == null) decoded else {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                .also { if (it !== decoded) decoded.recycle() }
        }
        val longest = max(upright.width, upright.height)
        if (longest <= maxEdgePx) return upright
        val scale = maxEdgePx.toFloat() / longest
        return Bitmap.createScaledBitmap(
            upright,
            (upright.width * scale).toInt().coerceAtLeast(1),
            (upright.height * scale).toInt().coerceAtLeast(1),
            true,
        ).also { if (it !== upright) upright.recycle() }
    }

    private fun matrixFor(orientation: Int): Matrix? {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return null
        }
        return matrix
    }
}

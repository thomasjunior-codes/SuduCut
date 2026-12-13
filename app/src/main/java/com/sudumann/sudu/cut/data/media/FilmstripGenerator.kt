package com.sudumann.sudu.cut.data.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

/**
 * Pulls still frames out of videos for the timeline filmstrip.
 *
 * All extraction runs on one background thread: MediaMetadataRetriever is not thread-safe, and a
 * single queue lets the UI cancel requests for tiles that scrolled off screen before they run.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FilmstripGenerator(private val context: Context) {

    private val dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    // Only touched from [dispatcher].
    private val retrievers = LinkedHashMap<String, MediaMetadataRetriever>()

    /** Returns a frame no taller than [heightPx], or null if the file cannot be read. */
    suspend fun frame(uri: String, timeMs: Long, heightPx: Int): Bitmap? = withContext(dispatcher) {
        val key = "$uri@$timeMs@$heightPx"
        cache.get(key)?.let { return@withContext it }
        val bitmap = runCatching { extract(uri, timeMs, heightPx) }.getOrNull()
        if (bitmap != null) cache.put(key, bitmap)
        bitmap
    }

    private fun extract(uri: String, timeMs: Long, heightPx: Int): Bitmap? {
        val retriever = retrievers.getOrPut(uri) {
            // Keep a handful open; the oldest is closed when the list grows.
            if (retrievers.size >= MAX_OPEN) {
                val oldest = retrievers.keys.first()
                retrievers.remove(oldest)?.release()
            }
            MediaMetadataRetriever().apply { setDataSource(context, Uri.parse(uri)) }
        }
        val timeUs = timeMs * 1000L
        val width = heightPx * 16 / 9
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, width, heightPx)
        } else {
            val full = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val scale = heightPx.toFloat() / full.height
            val scaled = Bitmap.createScaledBitmap(full, (full.width * scale).toInt().coerceAtLeast(1), heightPx, true)
            if (scaled !== full) full.recycle()
            scaled
        }
    }

    suspend fun close() = withContext(dispatcher) {
        retrievers.values.forEach { runCatching { it.release() } }
        retrievers.clear()
        cache.evictAll()
    }

    private companion object {
        const val CACHE_BYTES = 24 * 1024 * 1024
        const val MAX_OPEN = 4
    }
}

package com.sudumann.sudu.cut.ui.editor.timeline

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.sudumann.sudu.cut.data.media.FilmstripGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Frames for the filmstrip, as observable state: the timeline reads [get] while drawing and
 * redraws by itself when [load] drops a new frame in.
 */
class FilmstripStore(private val generator: FilmstripGenerator) {

    private val frames = mutableStateMapOf<String, ImageBitmap>()

    fun get(uri: String, timeMs: Long): ImageBitmap? = frames[key(uri, timeMs)]

    suspend fun load(uri: String, timeMs: Long) {
        val key = key(uri, timeMs)
        if (frames.containsKey(key)) return
        val bitmap = generator.frame(uri, bucket(timeMs), FRAME_HEIGHT_PX) ?: return
        frames[key] = bitmap.asImageBitmap()
    }

    fun close(scope: CoroutineScope) {
        scope.launch { generator.close() }
    }

    companion object {
        const val BUCKET_MS = 500L
        const val FRAME_HEIGHT_PX = 160

        fun bucket(timeMs: Long): Long = (timeMs.coerceAtLeast(0L) / BUCKET_MS) * BUCKET_MS

        private fun key(uri: String, timeMs: Long) = "$uri@${bucket(timeMs)}"
    }
}

package com.sudumann.sudu.cut.data.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Decodes an audio file and returns its loudness as one peak (0..1) per [PEAK_WINDOW_MS].
 * The timeline draws the waveform bar from this.
 */
class WaveformExtractor(private val context: Context) {

    suspend fun peaks(uri: String): FloatArray? = withContext(Dispatchers.IO) {
        runCatching { decode(Uri.parse(uri)) }.getOrNull()
    }

    private suspend fun decode(uri: Uri): FloatArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var framesPerWindow = max(1, sampleRate * PEAK_WINDOW_MS / 1000)

            var peaks = FloatArray(1024)
            var peakCount = 0
            var windowMax = 0
            var windowFrames = 0

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone && peakCount < MAX_PEAKS) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val buffer = codec.getInputBuffer(inIndex) ?: continue
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outIndex >= 0 -> {
                        val out = codec.getOutputBuffer(outIndex)
                        if (out != null && info.size > 0) {
                            out.position(info.offset)
                            out.limit(info.offset + info.size)
                            val samples = out.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            while (samples.remaining() >= channels) {
                                var frameMax = 0
                                repeat(channels) { frameMax = max(frameMax, abs(samples.get().toInt())) }
                                windowMax = max(windowMax, frameMax)
                                if (++windowFrames >= framesPerWindow) {
                                    if (peakCount == peaks.size) peaks = peaks.copyOf(peaks.size * 2)
                                    peaks[peakCount++] = windowMax / 32768f
                                    windowMax = 0
                                    windowFrames = 0
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val changed = codec.outputFormat
                        sampleRate = changed.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = changed.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        framesPerWindow = max(1, sampleRate * PEAK_WINDOW_MS / 1000)
                    }
                }
            }
            if (peakCount == 0) return null
            val loudest = (0 until peakCount).maxOf { peaks[it] }.coerceAtLeast(0.001f)
            return FloatArray(peakCount) { (peaks[it] / loudest).coerceIn(0f, 1f) }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    companion object {
        const val PEAK_WINDOW_MS = 50
        private const val TIMEOUT_US = 10_000L
        private const val MAX_PEAKS = 20 * 60 * 20 // twenty minutes
    }
}

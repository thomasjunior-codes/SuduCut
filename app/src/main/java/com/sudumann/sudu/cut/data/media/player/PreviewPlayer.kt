package com.sudumann.sudu.cut.data.media.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.sudumann.sudu.cut.data.media.effects.ClipEffects
import com.sudumann.sudu.cut.domain.editor.AudioFades
import com.sudumann.sudu.cut.domain.editor.TimelineMath
import com.sudumann.sudu.cut.domain.model.AudioClip
import com.sudumann.sudu.cut.domain.model.VideoClip
import kotlin.math.abs

/**
 * Plays the project: the video track as one ExoPlaylist (one item per clip, trimmed with a
 * clipping configuration) plus a second ExoPlayer for the music track.
 *
 * The player knows nothing about the editor state. The ViewModel feeds it clips and reads the
 * timeline position back; this class only translates between timeline time and player time.
 */
@OptIn(UnstableApi::class)
class PreviewPlayer(context: Context) {

    interface Listener {
        fun onPlayingChanged(isPlaying: Boolean)
        fun onEnded()
        fun onError(message: String)
    }

    private val appContext = context.applicationContext

    val video: ExoPlayer = ExoPlayer.Builder(appContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .build()

    private val music: ExoPlayer = ExoPlayer.Builder(appContext).build()

    var listener: Listener? = null

    private var clips: List<VideoClip> = emptyList()
    private var loadedSignature: List<Triple<String, Long, Long>> = emptyList()
    private var effectsPipelineOn = false
    private var appliedEffectsKey: Int? = null

    private var musicSignature: Triple<String, Long, Long>? = null
    private var musicClipId: String? = null

    private val videoListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            listener?.onPlayingChanged(isPlaying)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) listener?.onEnded()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            applyClipParameters()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex) applyClipParameters()
        }

        override fun onPlayerError(error: PlaybackException) {
            listener?.onError(error.message ?: error.errorCodeName)
        }
    }

    init {
        video.addListener(videoListener)
    }

    val isPlaying: Boolean get() = video.isPlaying

    /** Feeds the current video track. Only rebuilds the playlist if a clip's source range changed. */
    fun setClips(newClips: List<VideoClip>, timelineMs: Long) {
        clips = newClips
        val signature = newClips.map { Triple(it.uri, it.sourceStartMs, it.sourceEndMs) }
        if (signature != loadedSignature) {
            loadedSignature = signature
            if (newClips.isEmpty()) {
                video.clearMediaItems()
                return
            }
            // The effect pipeline has to exist before the first prepare(), so decide it now.
            newClips.firstOrNull()?.let { first ->
                val effects = ClipEffects.forClip(first)
                if (effects.isNotEmpty() && !effectsPipelineOn) {
                    video.setVideoEffects(effects)
                    effectsPipelineOn = true
                    appliedEffectsKey = null
                }
            }
            val location = TimelineMath.locate(newClips, timelineMs)
            video.setMediaItems(
                newClips.map(::toMediaItem),
                location?.index ?: 0,
                location?.playerPositionMs ?: 0L,
            )
            video.prepare()
        }
        applyClipParameters()
    }

    fun seekToTimeline(timelineMs: Long) {
        val location = TimelineMath.locate(clips, timelineMs) ?: return
        video.seekTo(location.index, location.playerPositionMs)
        applyClipParameters()
    }

    fun currentTimelineMs(): Long =
        TimelineMath.toTimelineMs(clips, video.currentMediaItemIndex, video.currentPosition)

    fun play() {
        if (clips.isEmpty()) return
        if (video.playbackState == Player.STATE_ENDED) seekToTimeline(0L)
        if (video.playbackState == Player.STATE_IDLE) video.prepare()
        video.play()
    }

    fun pause() {
        video.pause()
        music.pause()
    }

    // ------------------------------------------------------------------ per-clip parameters

    private fun applyClipParameters() {
        val clip = clips.getOrNull(video.currentMediaItemIndex) ?: return
        // Pitch stays put when the speed changes; the exporter is configured the same way.
        val wanted = PlaybackParameters(clip.speed, 1f)
        if (video.playbackParameters != wanted) video.playbackParameters = wanted
        video.volume = clip.volume.coerceIn(0f, 1f)
        applyEffects(clip)
    }

    private fun applyEffects(clip: VideoClip) {
        val effects = ClipEffects.forClip(clip)
        val key = java.util.Objects.hash(clip.rotation, clip.flipH, clip.flipV, clip.filterId)
        if (appliedEffectsKey == key) return
        if (!effectsPipelineOn) {
            if (effects.isEmpty()) {
                appliedEffectsKey = key
                return
            }
            // First effect of the session: the pipeline must be set up before prepare().
            val index = video.currentMediaItemIndex
            val position = video.currentPosition
            val resume = video.playWhenReady
            video.setVideoEffects(effects)
            effectsPipelineOn = true
            video.stop()
            video.prepare()
            video.seekTo(index, position)
            video.playWhenReady = resume
        } else {
            video.setVideoEffects(effects)
        }
        appliedEffectsKey = key
    }

    private fun toMediaItem(clip: VideoClip): MediaItem =
        MediaItem.Builder()
            .setUri(Uri.parse(clip.uri))
            .setMediaId(clip.id)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clip.sourceStartMs)
                    .setEndPositionMs(clip.sourceEndMs)
                    .build(),
            )
            .build()

    // ------------------------------------------------------------------ music

    /** Keeps the music player in step with the playhead. Call on every position update. */
    fun syncMusic(audio: List<AudioClip>, timelineMs: Long, playing: Boolean, forceSeek: Boolean = false) {
        val active = audio.firstOrNull {
            timelineMs >= it.startTimeOnTimelineMs && timelineMs < it.endTimeOnTimelineMs
        }
        if (active == null) {
            if (music.playWhenReady) music.playWhenReady = false
            return
        }

        val signature = Triple(active.uri, active.trimStartMs, active.trimEndMs)
        if (musicClipId != active.id || musicSignature != signature) {
            musicClipId = active.id
            musicSignature = signature
            music.setMediaItem(
                MediaItem.Builder()
                    .setUri(Uri.parse(active.uri))
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(active.trimStartMs)
                            .setEndPositionMs(active.trimEndMs)
                            .build(),
                    )
                    .build(),
            )
            music.prepare()
            music.seekTo(timelineMs - active.startTimeOnTimelineMs)
        } else if (forceSeek || abs(music.currentPosition - (timelineMs - active.startTimeOnTimelineMs)) > DRIFT_LIMIT_MS) {
            music.seekTo(timelineMs - active.startTimeOnTimelineMs)
        }
        music.volume = AudioFades.gainAt(active, timelineMs - active.startTimeOnTimelineMs)
        music.playWhenReady = playing
    }

    fun release() {
        video.removeListener(videoListener)
        video.release()
        music.release()
    }

    private companion object {
        const val DRIFT_LIMIT_MS = 250L
    }
}

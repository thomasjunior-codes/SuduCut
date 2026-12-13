package com.sudumann.sudu.cut.domain.editor

import com.sudumann.sudu.cut.domain.model.AudioClip

/** Volume of a music clip at a point inside it, including its fade-in and fade-out ramps. */
object AudioFades {

    /** [offsetMs] is measured from the start of the clip on the timeline. Result is 0..1. */
    fun gainAt(clip: AudioClip, offsetMs: Long): Float {
        val duration = clip.durationMs
        if (duration <= 0L || offsetMs < 0L || offsetMs > duration) return 0f
        var gain = clip.volume.coerceIn(0f, 1f)
        if (clip.fadeInMs > 0L && offsetMs < clip.fadeInMs) {
            gain *= offsetMs.toFloat() / clip.fadeInMs
        }
        val fromEnd = duration - offsetMs
        if (clip.fadeOutMs > 0L && fromEnd < clip.fadeOutMs) {
            gain *= fromEnd.toFloat() / clip.fadeOutMs
        }
        return gain.coerceIn(0f, 1f)
    }
}

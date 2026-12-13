package com.sudumann.sudu.cut.data.media.effects

import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import com.sudumann.sudu.cut.domain.editor.FilterPresets
import com.sudumann.sudu.cut.domain.model.VideoClip

/**
 * The per-clip video effects (rotation, flips, colour filter) as Media3 effects.
 * The live preview and the exporter both call this, so what you see is what you export.
 */
@OptIn(UnstableApi::class)
object ClipEffects {

    fun forClip(clip: VideoClip): List<Effect> {
        val effects = mutableListOf<Effect>()

        // The model stores flips as seen on screen (after the user's rotation). Media3 flips
        // first and rotates second, so for a quarter turn the two axes trade places.
        val quarterTurn = clip.rotation % 180 != 0
        val flipX = if (quarterTurn) clip.flipV else clip.flipH
        val flipY = if (quarterTurn) clip.flipH else clip.flipV

        if (clip.rotation != 0 || flipX || flipY) {
            effects += ScaleAndRotateTransformation.Builder()
                .setScale(if (flipX) -1f else 1f, if (flipY) -1f else 1f)
                // Media3 rotates counter-clockwise; the model is clockwise.
                .setRotationDegrees(((360 - clip.rotation) % 360).toFloat())
                .build()
        }

        FilterPresets.byId(clip.filterId)?.let { preset ->
            val matrix = preset.matrix
            effects += RgbMatrix { _, _ -> matrix }
        }
        return effects
    }
}

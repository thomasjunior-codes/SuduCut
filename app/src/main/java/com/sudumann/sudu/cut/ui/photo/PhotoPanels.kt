package com.sudumann.sudu.cut.ui.photo

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.domain.editor.FilterPresets
import com.sudumann.sudu.cut.domain.model.CropRatio
import com.sudumann.sudu.cut.domain.model.FrameStyle
import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.domain.model.OverlayType
import com.sudumann.sudu.cut.domain.model.PhotoAdjust
import com.sudumann.sudu.cut.domain.model.PhotoEffect
import com.sudumann.sudu.cut.domain.model.PhotoProject
import com.sudumann.sudu.cut.domain.photo.ColorMath
import com.sudumann.sudu.cut.ui.editor.BackgroundColors
import com.sudumann.sudu.cut.ui.editor.ColorDot
import com.sudumann.sudu.cut.ui.editor.Emojis
import com.sudumann.sudu.cut.ui.editor.LabeledSlider
import com.sudumann.sudu.cut.ui.editor.SwatchColors
import com.sudumann.sudu.cut.ui.editor.TextEditDialog
import com.sudumann.sudu.cut.ui.editor.filterLabel
import com.sudumann.sudu.cut.ui.theme.Coral
import com.sudumann.sudu.cut.ui.theme.Outline
import kotlin.math.roundToInt

/** The strip of controls under the preview: one panel per tab. */
@Composable
fun PhotoPanel(
    tab: PhotoTab,
    project: PhotoProject,
    selectedOverlayId: String?,
    thumbnail: Bitmap?,
    vm: PhotoEditorViewModel,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(PANEL_HEIGHT)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        when (tab) {
            PhotoTab.CROP -> CropPanel(project, vm)
            PhotoTab.FILTER -> FilterPanel(project, thumbnail, vm)
            PhotoTab.ADJUST -> AdjustPanel(project.adjust, vm)
            PhotoTab.EFFECT -> EffectPanel(project, vm)
            PhotoTab.TEXT -> TextPanel(project, selectedOverlayId, vm)
            PhotoTab.STICKER -> StickerPanel(project, selectedOverlayId, vm)
            PhotoTab.FRAME -> FramePanel(project, vm)
        }
    }
}

private val PANEL_HEIGHT = 172.dp

// ------------------------------------------------------------------------------ crop

@Composable
private fun CropPanel(project: PhotoProject, vm: PhotoEditorViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CropRatio.entries.forEach { ratio ->
                FilterChip(
                    selected = project.crop.ratio == ratio,
                    onClick = { vm.setCropRatio(ratio) },
                    label = { Text(ratio.label) },
                )
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolButton(Icons.Filled.Rotate90DegreesCw, R.string.photo_crop_rotate, vm::rotateCrop)
            ToolButton(Icons.Filled.Flip, R.string.photo_crop_flip_h, vm::flipCropHorizontally)
            ToolButton(Icons.Filled.Flip, R.string.photo_crop_flip_v, vm::flipCropVertically, rotateIcon = true)
            ToolButton(Icons.Filled.RestartAlt, R.string.photo_crop_reset, vm::resetCrop)
        }
        Text(
            stringResource(R.string.photo_crop_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ToolButton(
    icon: ImageVector,
    @StringRes label: Int,
    onClick: () -> Unit,
    rotateIcon: Boolean = false,
) {
    TextButton(onClick = onClick) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier
                .size(20.dp)
                .then(if (rotateIcon) Modifier.rotate(90f) else Modifier),
        )
        Spacer(Modifier.width(6.dp))
        Text(stringResource(label))
    }
}

// ------------------------------------------------------------------------------ filter

@Composable
private fun FilterPanel(project: PhotoProject, thumbnail: Bitmap?, vm: PhotoEditorViewModel) {
    val image = remember(thumbnail) { thumbnail?.asImageBitmap() }
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(listOf<String?>(null) + FilterPresets.all.map { it.id }) { id ->
            val selected = project.filterId == id
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clickable { vm.setFilter(id) },
            ) {
                val shape = RoundedCornerShape(10.dp)
                val matrix = remember(id) {
                    ColorMatrix(ColorMath.photoMatrix(id, PhotoAdjust(), PhotoEffect.NONE, 0f))
                }
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(shape)
                        .border(BorderStroke(if (selected) 2.5.dp else 1.dp, if (selected) Coral else Outline), shape),
                ) {
                    if (image != null) {
                        Image(
                            bitmap = image,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            colorFilter = ColorFilter.colorMatrix(matrix),
                            modifier = Modifier.size(76.dp),
                        )
                    }
                }
                Text(
                    stringResource(filterLabel(id)),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) Coral else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

// ------------------------------------------------------------------------------ adjust

@Composable
private fun AdjustPanel(adjust: PhotoAdjust, vm: PhotoEditorViewModel) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        AdjustSlider(R.string.photo_adjust_brightness, adjust.brightness, -1f..1f, vm) { adjust.copy(brightness = it) }
        AdjustSlider(R.string.photo_adjust_contrast, adjust.contrast, -1f..1f, vm) { adjust.copy(contrast = it) }
        AdjustSlider(R.string.photo_adjust_warmth, adjust.warmth, -1f..1f, vm) { adjust.copy(warmth = it) }
        AdjustSlider(R.string.photo_adjust_saturation, adjust.saturation, -1f..1f, vm) { adjust.copy(saturation = it) }
        AdjustSlider(R.string.photo_adjust_vignette, adjust.vignette, 0f..1f, vm) { adjust.copy(vignette = it) }
        TextButton(onClick = vm::resetAdjust, enabled = !adjust.isNeutral) {
            Text(stringResource(R.string.photo_adjust_reset))
        }
    }
}

@Composable
private fun AdjustSlider(
    @StringRes label: Int,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    vm: PhotoEditorViewModel,
    update: (Float) -> PhotoAdjust,
) {
    LabeledSlider(
        label = stringResource(label),
        valueText = (value * 100).roundToInt().toString(),
        value = value,
        range = range,
        onChange = { vm.setAdjustLive(update(it)) },
        onFinished = vm::commitLive,
    )
}

// ------------------------------------------------------------------------------ effect

@StringRes
private fun effectLabel(effect: PhotoEffect): Int = when (effect) {
    PhotoEffect.NONE -> R.string.photo_effect_none
    PhotoEffect.GRAIN -> R.string.photo_effect_grain
    PhotoEffect.GLOW -> R.string.photo_effect_glow
    PhotoEffect.MATTE -> R.string.photo_effect_matte
    PhotoEffect.LIGHT_LEAK -> R.string.photo_effect_light_leak
    PhotoEffect.PIXELATE -> R.string.photo_effect_pixelate
}

@Composable
private fun EffectPanel(project: PhotoProject, vm: PhotoEditorViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PhotoEffect.entries.forEach { effect ->
                FilterChip(
                    selected = project.effect == effect,
                    onClick = { vm.setEffect(effect) },
                    label = { Text(stringResource(effectLabel(effect))) },
                )
            }
        }
        if (project.effect != PhotoEffect.NONE) {
            LabeledSlider(
                label = stringResource(R.string.photo_effect_strength),
                valueText = "${(project.effectStrength * 100).roundToInt()}%",
                value = project.effectStrength,
                range = 0f..1f,
                onChange = vm::setEffectStrengthLive,
                onFinished = vm::commitLive,
            )
        }
    }
}

// ------------------------------------------------------------------------------ text and stickers

private fun PhotoProject.selectedOverlay(id: String?, type: OverlayType): OverlayItem? =
    overlays.firstOrNull { it.id == id && it.type == type }

@Composable
private fun OverlayControls(item: OverlayItem, vm: PhotoEditorViewModel) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        LabeledSlider(
            label = stringResource(R.string.overlay_size),
            valueText = "${(item.scale * 100).roundToInt()}%",
            value = item.scale,
            range = 0.2f..4f,
            onChange = { vm.setOverlayScaleLive(item.id, it) },
            onFinished = vm::commitLive,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { vm.duplicateOverlay(item.id) }) {
            Icon(Icons.Filled.ContentCopy, stringResource(R.string.overlay_duplicate))
        }
        IconButton(onClick = { vm.deleteOverlay(item.id) }) {
            Icon(Icons.Filled.Delete, stringResource(R.string.tool_delete), tint = MaterialTheme.colorScheme.error)
        }
    }
}

private sealed interface TextDialog {
    data object New : TextDialog
    data class Edit(val item: OverlayItem) : TextDialog
}

@Composable
private fun TextPanel(project: PhotoProject, selectedId: String?, vm: PhotoEditorViewModel) {
    val selected = project.selectedOverlay(selectedId, OverlayType.TEXT)
    var dialog by remember { mutableStateOf<TextDialog?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { dialog = TextDialog.New }) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.text_add))
            }
            if (selected != null) {
                TextButton(onClick = { dialog = TextDialog.Edit(selected) }) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.text_edit))
                }
            }
        }
        if (selected != null) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SwatchColors) { color ->
                    ColorDot(color, selected.colorArgb == color) { vm.updateText(selected.id, selected.content, color) }
                }
            }
            OverlayControls(selected, vm)
        } else {
            Text(
                stringResource(R.string.photo_text_hint_photo),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    dialog?.let { target ->
        val initial = (target as? TextDialog.Edit)?.item
        TextEditDialog(
            initialText = initial?.content.orEmpty(),
            initialColor = initial?.colorArgb ?: 0xFFFFFFFFL,
            onConfirm = { text, color ->
                if (initial == null) vm.addText(text, color) else vm.updateText(initial.id, text, color)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
    }
}

@Composable
private fun StickerPanel(project: PhotoProject, selectedId: String?, vm: PhotoEditorViewModel) {
    val selected = project.selectedOverlay(selectedId, OverlayType.STICKER)
    Column {
        if (selected != null) OverlayControls(selected, vm)
        LazyHorizontalGrid(
            rows = GridCells.Fixed(if (selected != null) 1 else 2),
            modifier = Modifier.fillMaxWidth().height(if (selected != null) 56.dp else 100.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(Emojis) { emoji ->
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { vm.addSticker(emoji) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(emoji, fontSize = 28.sp)
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------ frame

@StringRes
private fun frameLabel(style: FrameStyle): Int = when (style) {
    FrameStyle.NONE -> R.string.photo_frame_none
    FrameStyle.SOLID -> R.string.photo_frame_solid
    FrameStyle.POLAROID -> R.string.photo_frame_polaroid
    FrameStyle.ROUNDED -> R.string.photo_frame_rounded
}

@Composable
private fun FramePanel(project: PhotoProject, vm: PhotoEditorViewModel) {
    val frame = project.frame
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FrameStyle.entries.forEach { style ->
                FilterChip(
                    selected = frame.style == style,
                    onClick = { vm.setFrameStyle(style) },
                    label = { Text(stringResource(frameLabel(style))) },
                )
            }
        }
        if (frame.style != FrameStyle.NONE) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(BackgroundColors) { color ->
                    ColorDot(color, frame.colorArgb == color) { vm.setFrameColor(color) }
                }
            }
            LabeledSlider(
                label = stringResource(R.string.photo_frame_thickness),
                valueText = "${(frame.thickness * 100).roundToInt()}%",
                value = frame.thickness,
                range = 0.01f..0.2f,
                onChange = vm::setFrameThicknessLive,
                onFinished = vm::commitLive,
            )
        }
    }
}

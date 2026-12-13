package com.sudumann.sudu.cut.ui.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.domain.editor.FilterPresets
import com.sudumann.sudu.cut.domain.model.AspectRatio
import com.sudumann.sudu.cut.domain.model.AudioClip
import com.sudumann.sudu.cut.domain.model.BackgroundStyle
import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.domain.model.OverlayType
import com.sudumann.sudu.cut.domain.model.VideoClip
import com.sudumann.sudu.cut.domain.model.VideoProject
import com.sudumann.sudu.cut.ui.theme.Coral
import com.sudumann.sudu.cut.ui.theme.Outline
import com.sudumann.sudu.cut.ui.theme.SurfaceCard
import kotlin.math.roundToInt

internal val SwatchColors = listOf(
    0xFFFFFFFFL, 0xFF000000L, 0xFFFF4081L, 0xFFFFD54FL, 0xFF4DD0E1L, 0xFF81C784L, 0xFF9C8CFFL,
)

internal val BackgroundColors = listOf(
    0xFF000000L, 0xFFFFFFFFL, 0xFF1E1E1EL, 0xFFFF4081L, 0xFF1565C0L, 0xFF2E7D32L, 0xFFF9A825L,
)

internal val Emojis = listOf(
    "😀", "😂", "🥰", "😎", "🤩", "😭", "😡", "🤔", "🥳", "😴",
    "👍", "👏", "🙌", "💪", "🙏", "👀", "🔥", "💯", "✨", "🎉",
    "❤️", "💔", "💖", "⭐", "🌈", "☀️", "🌙", "⚡", "❄️", "🌸",
    "🎵", "🎬", "📸", "🎁", "🏆", "👑", "💎", "🚀", "🍕", "🍔",
)

/** The sub-panel that sits right above the timeline for the active tool. */
@OptIn(UnstableApi::class)
@Composable
fun ToolPanel(
    tool: EditorTool,
    state: EditorUiState,
    project: VideoProject,
    vm: EditorViewModel,
    onPickMusic: () -> Unit,
    onPickPip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(SurfaceCard)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(titleFor(tool)),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = vm::closePanel, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Filled.Check, stringResource(R.string.action_done), tint = MaterialTheme.colorScheme.primary)
            }
        }
        when (tool) {
            EditorTool.CANVAS -> CanvasPanel(project, vm)
            EditorTool.MUSIC -> MusicPanel(state, project, vm, onPickMusic)
            EditorTool.STICKER -> StickerPanel(state, project, vm)
            EditorTool.TEXT -> TextPanel(state, project, vm)
            EditorTool.FILTER -> FilterPanel(project, vm)
            EditorTool.PIP -> PipPanel(state, project, vm, onPickPip)
            EditorTool.TRIM -> TrimPanel(project, vm)
            EditorTool.SPEED -> SpeedPanel(project, vm)
            EditorTool.VOLUME -> VolumePanel(state, project, vm)
            EditorTool.TRANSFORM -> TransformPanel(vm)
            EditorTool.SPLIT, EditorTool.DELETE -> Unit
        }
    }
}

@StringRes
private fun titleFor(tool: EditorTool): Int = when (tool) {
    EditorTool.CANVAS -> R.string.tool_canvas
    EditorTool.MUSIC -> R.string.tool_music
    EditorTool.STICKER -> R.string.tool_sticker
    EditorTool.TEXT -> R.string.tool_text
    EditorTool.FILTER -> R.string.tool_filter
    EditorTool.PIP -> R.string.tool_pip
    EditorTool.TRIM -> R.string.tool_trim
    EditorTool.SPLIT -> R.string.tool_split
    EditorTool.DELETE -> R.string.tool_delete
    EditorTool.SPEED -> R.string.tool_speed
    EditorTool.VOLUME -> R.string.tool_volume
    EditorTool.TRANSFORM -> R.string.tool_transform
}

// ------------------------------------------------------------------------------ small parts

@Composable
internal fun ColorDot(colorArgb: Long, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color(colorArgb.toInt()))
            .border(
                BorderStroke(if (selected) 2.5.dp else 1.dp, if (selected) Coral else Outline),
                CircleShape,
            )
            .clickable(onClick = onClick),
    )
}

@Composable
internal fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
        )
    }
}

private fun VideoProject.targetClip(vm: EditorViewModel): VideoClip? {
    val id = vm.targetClipId() ?: return null
    return tracks.video.firstOrNull { it.id == id }
}

// ------------------------------------------------------------------------------ canvas

@Composable
private fun CanvasPanel(project: VideoProject, vm: EditorViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(AspectRatio.entries.toList()) { ratio ->
                FilterChip(
                    selected = project.aspectRatio == ratio,
                    onClick = { vm.setAspectRatio(ratio) },
                    label = {
                        Text(if (ratio == AspectRatio.ORIGINAL) stringResource(R.string.ratio_original) else ratio.label)
                    },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = project.backgroundStyle is BackgroundStyle.Blur,
                onClick = { vm.setBackground(BackgroundStyle.Blur()) },
                label = { Text(stringResource(R.string.canvas_blur)) },
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(BackgroundColors) { color ->
                    val selected = (project.backgroundStyle as? BackgroundStyle.Solid)?.colorArgb == color
                    ColorDot(color, selected) { vm.setBackground(BackgroundStyle.Solid(color)) }
                }
            }
        }
        (project.backgroundStyle as? BackgroundStyle.Blur)?.let { blur ->
            LabeledSlider(
                label = stringResource(R.string.canvas_blur_amount),
                valueText = "${(blur.intensity * 100).roundToInt()}%",
                value = blur.intensity,
                range = 0.1f..1f,
                onChange = vm::setBlurIntensityLive,
                onFinished = vm::commitLive,
            )
        }
    }
}

// ------------------------------------------------------------------------------ music

@Composable
private fun MusicPanel(state: EditorUiState, project: VideoProject, vm: EditorViewModel, onPickMusic: () -> Unit) {
    val selected: AudioClip? = (state.selection as? Selection.Audio)?.let { sel ->
        project.tracks.audio.firstOrNull { it.id == sel.id }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onPickMusic) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.music_add))
            }
            if (selected != null) {
                Text(
                    selected.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = vm::deleteSelection) {
                    Icon(Icons.Filled.Delete, stringResource(R.string.tool_delete), tint = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (selected == null) {
            Text(
                stringResource(if (project.tracks.audio.isEmpty()) R.string.music_hint_empty else R.string.music_hint_select),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LabeledSlider(
                label = stringResource(R.string.panel_volume),
                valueText = "${(selected.volume * 100).roundToInt()}%",
                value = selected.volume,
                range = 0f..1f,
                onChange = { vm.setAudioVolumeLive(selected.id, it) },
                onFinished = vm::commitLive,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LabeledSlider(
                    label = stringResource(R.string.music_fade_in),
                    valueText = "%.1fs".format(selected.fadeInMs / 1000f),
                    value = selected.fadeInMs / 1000f,
                    range = 0f..5f,
                    onChange = { vm.setAudioFadesLive(selected.id, (it * 1000).toLong(), selected.fadeOutMs) },
                    onFinished = vm::commitLive,
                    modifier = Modifier.weight(1f),
                )
                LabeledSlider(
                    label = stringResource(R.string.music_fade_out),
                    valueText = "%.1fs".format(selected.fadeOutMs / 1000f),
                    value = selected.fadeOutMs / 1000f,
                    range = 0f..5f,
                    onChange = { vm.setAudioFadesLive(selected.id, selected.fadeInMs, (it * 1000).toLong()) },
                    onFinished = vm::commitLive,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

// ------------------------------------------------------------------------------ overlays

private fun selectedOverlay(state: EditorUiState, project: VideoProject, type: OverlayType): OverlayItem? =
    (state.selection as? Selection.Overlay)?.let { sel ->
        project.overlays.firstOrNull { it.id == sel.id && it.type == type }
    }

@Composable
private fun OverlayControls(item: OverlayItem, vm: EditorViewModel) {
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
        IconButton(onClick = vm::deleteSelection) {
            Icon(Icons.Filled.Delete, stringResource(R.string.tool_delete), tint = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun StickerPanel(state: EditorUiState, project: VideoProject, vm: EditorViewModel) {
    val selected = selectedOverlay(state, project, OverlayType.STICKER)
    Column {
        if (selected != null) OverlayControls(selected, vm)
        LazyHorizontalGrid(
            rows = GridCells.Fixed(2),
            modifier = Modifier.fillMaxWidth().height(96.dp),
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

@Composable
private fun TextPanel(state: EditorUiState, project: VideoProject, vm: EditorViewModel) {
    val selected = selectedOverlay(state, project, OverlayType.TEXT)
    var dialogFor by remember { mutableStateOf<DialogTarget?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { dialogFor = DialogTarget.New }) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.text_add))
            }
            if (selected != null) {
                TextButton(onClick = { dialogFor = DialogTarget.Edit(selected) }) {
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
                stringResource(R.string.text_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    dialogFor?.let { target ->
        val initial = (target as? DialogTarget.Edit)?.item
        TextEditDialog(
            initialText = initial?.content.orEmpty(),
            initialColor = initial?.colorArgb ?: 0xFFFFFFFFL,
            onConfirm = { text, color ->
                if (initial == null) vm.addText(text, color) else vm.updateText(initial.id, text, color)
                dialogFor = null
            },
            onDismiss = { dialogFor = null },
        )
    }
}

private sealed interface DialogTarget {
    data object New : DialogTarget
    data class Edit(val item: OverlayItem) : DialogTarget
}

@Composable
internal fun TextEditDialog(
    initialText: String,
    initialColor: Long,
    onConfirm: (String, Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initialText) }
    var color by remember { mutableStateOf(initialColor) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.text_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(120) },
                    placeholder = { Text(stringResource(R.string.text_dialog_placeholder)) },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SwatchColors) { swatch -> ColorDot(swatch, color == swatch) { color = swatch } }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text.trim(), color) }, enabled = text.isNotBlank()) {
                Text(stringResource(R.string.action_done))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun PipPanel(state: EditorUiState, project: VideoProject, vm: EditorViewModel, onPickPip: () -> Unit) {
    val selected = selectedOverlay(state, project, OverlayType.PIP)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilledTonalButton(onClick = onPickPip) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.pip_add))
        }
        if (selected != null) {
            OverlayControls(selected, vm)
        } else {
            Text(
                stringResource(R.string.pip_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ------------------------------------------------------------------------------ filter

@StringRes
internal fun filterLabel(id: String?): Int = when (id) {
    "mono" -> R.string.filter_mono
    "noir" -> R.string.filter_noir
    "sepia" -> R.string.filter_sepia
    "warm" -> R.string.filter_warm
    "cool" -> R.string.filter_cool
    "vivid" -> R.string.filter_vivid
    "fade" -> R.string.filter_fade
    "dream" -> R.string.filter_dream
    else -> R.string.filter_none
}

internal val SwatchSamples = listOf(Color(0xFFE57373), Color(0xFF81C784), Color(0xFF64B5F6), Color(0xFFFFD54F))

/** Runs a colour through a column-major 4x4 filter matrix, for the little previews. */
internal fun applyFilterMatrix(color: Color, m: FloatArray): Color {
    val r = color.red
    val g = color.green
    val b = color.blue
    return Color(
        red = (m[0] * r + m[4] * g + m[8] * b).coerceIn(0f, 1f),
        green = (m[1] * r + m[5] * g + m[9] * b).coerceIn(0f, 1f),
        blue = (m[2] * r + m[6] * g + m[10] * b).coerceIn(0f, 1f),
    )
}

@Composable
private fun FilterPanel(project: VideoProject, vm: EditorViewModel) {
    val clip = project.targetClip(vm)
    var applyToAll by remember { mutableStateOf(false) }
    Column {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(listOf<String?>(null) + FilterPresets.all.map { it.id }) { id ->
                val selected = clip?.filterId == id
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable { vm.setFilter(id, applyToAll) },
                ) {
                    val matrix = FilterPresets.byId(id)?.matrix
                    Row(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                BorderStroke(if (selected) 2.5.dp else 1.dp, if (selected) Coral else Outline),
                                RoundedCornerShape(10.dp),
                            ),
                    ) {
                        SwatchSamples.forEach { sample ->
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(56.dp)
                                    .background(if (matrix == null) sample else applyFilterMatrix(sample, matrix)),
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = applyToAll, onCheckedChange = { applyToAll = it })
            Text(
                stringResource(R.string.filter_apply_all),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ------------------------------------------------------------------------------ trim

@Composable
private fun TrimPanel(project: VideoProject, vm: EditorViewModel) {
    val clip = project.targetClip(vm) ?: return
    val total = (if (clip.totalDurationMs > 0L) clip.totalDurationMs else clip.sourceEndMs).coerceAtLeast(1L)
    Column {
        RangeSlider(
            value = clip.sourceStartMs.toFloat()..clip.sourceEndMs.toFloat(),
            onValueChange = { range -> vm.setTrimLive(range.start.toLong(), range.endInclusive.toLong()) },
            onValueChangeFinished = vm::commitLive,
            valueRange = 0f..total.toFloat(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTimecode(clip.sourceStartMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(R.string.trim_length, formatTimecode(clip.sourceDurationMs)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(formatTimecode(clip.sourceEndMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ------------------------------------------------------------------------------ speed and volume

private val SpeedPresets = listOf(0.5f, 1f, 1.5f, 2f, 3f, 4f)

@Composable
private fun SpeedPanel(project: VideoProject, vm: EditorViewModel) {
    val clip = project.targetClip(vm) ?: return
    Column {
        LabeledSlider(
            label = stringResource(R.string.tool_speed),
            valueText = "%.2fx".format(clip.speed),
            value = clip.speed,
            range = VideoClip.MIN_SPEED..VideoClip.MAX_SPEED,
            onChange = { vm.setSpeedLive((it * 20).roundToInt() / 20f) },
            onFinished = vm::commitLive,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(SpeedPresets) { preset ->
                FilterChip(
                    selected = kotlin.math.abs(clip.speed - preset) < 0.01f,
                    onClick = { vm.setSpeedLive(preset); vm.commitLive() },
                    label = { Text("${preset}x".replace(".0x", "x")) },
                )
            }
        }
    }
}

@Composable
private fun VolumePanel(state: EditorUiState, project: VideoProject, vm: EditorViewModel) {
    val audio = (state.selection as? Selection.Audio)?.let { sel -> project.tracks.audio.firstOrNull { it.id == sel.id } }
    val clip = if (audio == null) project.targetClip(vm) else null
    val volume = audio?.volume ?: clip?.volume ?: return

    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = {
            val target = if (volume > 0f) 0f else 1f
            if (audio != null) vm.setAudioVolumeLive(audio.id, target) else vm.setVolumeLive(target)
            vm.commitLive()
        }) {
            Icon(
                if (volume > 0f) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                stringResource(R.string.volume_mute),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
        LabeledSlider(
            label = stringResource(if (audio != null) R.string.volume_music else R.string.volume_clip),
            valueText = "${(volume * 100).roundToInt()}%",
            value = volume,
            range = 0f..1f,
            onChange = { if (audio != null) vm.setAudioVolumeLive(audio.id, it) else vm.setVolumeLive(it) },
            onFinished = vm::commitLive,
            modifier = Modifier.weight(1f),
        )
    }
}

// ------------------------------------------------------------------------------ transform

@Composable
private fun TransformPanel(vm: EditorViewModel) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalButton(onClick = vm::rotateClip, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.Rotate90DegreesCw, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.transform_rotate), maxLines = 1)
        }
        FilledTonalButton(onClick = vm::flipClipHorizontal, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.transform_flip_h), maxLines = 1)
        }
        FilledTonalButton(onClick = vm::flipClipVertical, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.SwapVert, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.transform_flip_v), maxLines = 1)
        }
    }
}

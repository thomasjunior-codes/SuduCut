package com.sudumann.sudu.cut.ui.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.ui.theme.SurfaceLow

private class ToolSpec(val tool: EditorTool, val icon: ImageVector, @StringRes val label: Int)

private val toolSpecs = listOf(
    ToolSpec(EditorTool.CANVAS, Icons.Filled.AspectRatio, R.string.tool_canvas),
    ToolSpec(EditorTool.MUSIC, Icons.Filled.MusicNote, R.string.tool_music),
    ToolSpec(EditorTool.STICKER, Icons.Filled.EmojiEmotions, R.string.tool_sticker),
    ToolSpec(EditorTool.TEXT, Icons.Filled.TextFields, R.string.tool_text),
    ToolSpec(EditorTool.FILTER, Icons.Filled.AutoFixHigh, R.string.tool_filter),
    ToolSpec(EditorTool.PIP, Icons.Filled.PictureInPictureAlt, R.string.tool_pip),
    ToolSpec(EditorTool.TRIM, Icons.Filled.ContentCut, R.string.tool_trim),
    ToolSpec(EditorTool.SPLIT, Icons.Filled.VerticalSplit, R.string.tool_split),
    ToolSpec(EditorTool.DELETE, Icons.Filled.Delete, R.string.tool_delete),
    ToolSpec(EditorTool.SPEED, Icons.Filled.Speed, R.string.tool_speed),
    ToolSpec(EditorTool.VOLUME, Icons.AutoMirrored.Filled.VolumeUp, R.string.tool_volume),
    ToolSpec(EditorTool.TRANSFORM, Icons.Filled.Rotate90DegreesCw, R.string.tool_transform),
)

/** The scrollable row of tools at the bottom of the studio. */
@Composable
fun ToolDock(
    activeTool: EditorTool?,
    onTool: (EditorTool) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(toolSpecs, key = { it.tool }) { spec ->
            val selected = spec.tool == activeTool
            val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            Column(
                modifier = Modifier
                    .width(64.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onTool(spec.tool) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(spec.icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                Text(
                    text = stringResource(spec.label),
                    style = MaterialTheme.typography.labelSmall,
                    color = tint,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

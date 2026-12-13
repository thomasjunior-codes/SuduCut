package com.sudumann.sudu.cut.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.domain.model.ExportResolution
import com.sudumann.sudu.cut.domain.model.ExportSettings

/** Back, save draft, undo/redo, resolution and frame-rate selector, and Export. */
@Composable
fun EditorTopBar(
    settings: ExportSettings,
    canUndo: Boolean,
    canRedo: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onResolution: (ExportResolution) -> Unit,
    onFps: (Int) -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(42.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
            }
            IconButton(onClick = onSave, modifier = Modifier.size(42.dp)) {
                Icon(Icons.Filled.Save, stringResource(R.string.editor_save_draft))
            }
            IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(42.dp)) {
                Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.editor_undo))
            }
            IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(42.dp)) {
                Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.editor_redo))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            QualityMenu(settings, onResolution, onFps)
            Button(
                onClick = onExport,
                contentPadding = ButtonDefaults.ContentPadding,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp),
            ) {
                Text(stringResource(R.string.editor_export))
            }
        }
    }
}

@Composable
private fun QualityMenu(
    settings: ExportSettings,
    onResolution: (ExportResolution) -> Unit,
    onFps: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) {
        Text(
            text = "${settings.resolution.label} · ${settings.fps}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        ExportResolution.entries.forEach { resolution ->
            DropdownMenuItem(
                text = { Text(resolution.label) },
                leadingIcon = { CheckSlot(settings.resolution == resolution) },
                onClick = { onResolution(resolution); open = false },
            )
        }
        HorizontalDivider()
        listOf(30, 60).forEach { fps ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.editor_fps_format, fps)) },
                leadingIcon = { CheckSlot(settings.fps == fps) },
                onClick = { onFps(fps); open = false },
            )
        }
    }
}

@Composable
private fun CheckSlot(checked: Boolean) {
    if (checked) {
        Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    } else {
        Icon(Icons.Filled.Check, contentDescription = null, tint = androidx.compose.ui.graphics.Color.Transparent)
    }
}

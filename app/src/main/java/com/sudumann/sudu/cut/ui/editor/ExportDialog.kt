package com.sudumann.sudu.cut.ui.editor

import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.domain.export.ExportMath
import com.sudumann.sudu.cut.domain.model.ExportResolution
import com.sudumann.sudu.cut.domain.model.VideoProject
import com.sudumann.sudu.cut.ui.common.shareMedia
import com.sudumann.sudu.cut.ui.common.viewMedia
import com.sudumann.sudu.cut.ui.theme.AccentTeal
import com.sudumann.sudu.cut.ui.theme.ErrorRed
import com.sudumann.sudu.cut.ui.theme.SurfaceCard

/**
 * The export sheet: settings, then progress, then the finished file (share / view) or an error.
 * While a render is running it cannot be dismissed by back or by tapping outside; the user has
 * to press Cancel export, so an export is never lost by accident.
 */
@Composable
fun ExportDialog(
    project: VideoProject,
    export: ExportState,
    onResolution: (ExportResolution) -> Unit,
    onFps: (Int) -> Unit,
    onMaxSizeMb: (Int) -> Unit,
    onStart: () -> Unit,
    onCancelExport: () -> Unit,
    onDismiss: () -> Unit,
) {
    val running = export is ExportState.Running
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = !running,
            dismissOnClickOutside = !running,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SurfaceCard,
            modifier = Modifier.padding(16.dp).fillMaxWidth().widthIn(max = 440.dp),
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (export) {
                    ExportState.Idle -> SettingsContent(
                        project = project,
                        onResolution = onResolution,
                        onFps = onFps,
                        onMaxSizeMb = onMaxSizeMb,
                        onStart = onStart,
                        onDismiss = onDismiss,
                    )
                    is ExportState.Running -> RunningContent(export.progressPercent, onCancelExport)
                    is ExportState.Done -> DoneContent(export, onDismiss)
                    is ExportState.Failed -> FailedContent(export.message, onStart, onDismiss)
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------ settings

@Composable
private fun SettingsContent(
    project: VideoProject,
    onResolution: (ExportResolution) -> Unit,
    onFps: (Int) -> Unit,
    onMaxSizeMb: (Int) -> Unit,
    onStart: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val settings = project.exportSettings
    val plan = ExportMath.plan(project)

    Text(stringResource(R.string.export_title), style = MaterialTheme.typography.titleLarge)

    SectionLabel(stringResource(R.string.export_resolution))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ExportResolution.entries.forEach { resolution ->
            FilterChip(
                selected = settings.resolution == resolution,
                onClick = { onResolution(resolution) },
                label = { Text(resolution.label) },
            )
        }
    }

    SectionLabel(stringResource(R.string.export_fps))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(30, 60).forEach { fps ->
            FilterChip(
                selected = settings.fps == fps,
                onClick = { onFps(fps) },
                label = { Text(stringResource(R.string.editor_fps_format, fps)) },
            )
        }
    }
    Text(
        stringResource(R.string.export_fps_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    SizeLimitRow(maxSizeMb = settings.maxSizeMb, onMaxSizeMb = onMaxSizeMb)

    Text(
        text = stringResource(
            R.string.export_summary,
            plan.width.toString(),
            plan.height.toString(),
            formatTimecode(plan.durationMs),
            Formatter.formatShortFileSize(context, plan.estimatedBytes),
        ),
        style = MaterialTheme.typography.bodyMedium,
    )
    when {
        plan.limitUnreachable -> Text(
            stringResource(
                R.string.export_hint_unreachable,
                Formatter.formatShortFileSize(context, plan.estimatedBytes),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = ErrorRed,
        )
        plan.limitedBySize -> Text(
            stringResource(R.string.export_hint_limited),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        Button(onClick = onStart, modifier = Modifier.padding(start = 8.dp)) {
            Text(stringResource(R.string.export_start))
        }
    }
}

@Composable
private fun SizeLimitRow(maxSizeMb: Int, onMaxSizeMb: (Int) -> Unit) {
    var limitOn by remember { mutableStateOf(maxSizeMb > 0) }
    var text by remember { mutableStateOf(if (maxSizeMb > 0) maxSizeMb.toString() else "") }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        SectionLabel(stringResource(R.string.export_limit_size))
        Switch(
            checked = limitOn,
            onCheckedChange = { on ->
                limitOn = on
                if (on) {
                    if (text.isEmpty()) text = DEFAULT_LIMIT_MB.toString()
                    onMaxSizeMb(text.toIntOrNull() ?: 0)
                } else {
                    onMaxSizeMb(0)
                }
            },
        )
    }
    if (limitOn) {
        OutlinedTextField(
            value = text,
            onValueChange = { raw ->
                val digits = raw.filter(Char::isDigit).take(MAX_LIMIT_DIGITS)
                text = digits
                onMaxSizeMb(digits.toIntOrNull() ?: 0)
            },
            label = { Text(stringResource(R.string.export_limit_mb_label)) },
            suffix = { Text(stringResource(R.string.export_limit_mb_suffix)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ------------------------------------------------------------------------------ running

@Composable
private fun RunningContent(percent: Int, onCancelExport: () -> Unit) {
    Text(stringResource(R.string.export_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.export_progress, percent), style = MaterialTheme.typography.titleMedium)
    LinearProgressIndicator(
        progress = { percent.coerceIn(0, 100) / 100f },
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        stringResource(R.string.export_keep_open),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onCancelExport) { Text(stringResource(R.string.export_cancel_running)) }
    }
}

// ------------------------------------------------------------------------------ done / failed

@Composable
private fun DoneContent(done: ExportState.Done, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = AccentTeal, modifier = Modifier.size(28.dp))
        Text(stringResource(R.string.export_done_title), style = MaterialTheme.typography.titleLarge)
    }
    Text(
        stringResource(
            R.string.export_done_detail,
            done.fileName,
            Formatter.formatShortFileSize(context, done.sizeBytes),
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) }
        OutlinedButton(onClick = { viewMedia(context, Uri.parse(done.uri), "video/mp4") }) {
            Text(stringResource(R.string.export_view))
        }
        Button(onClick = { shareMedia(context, Uri.parse(done.uri), "video/mp4") }) {
            Text(stringResource(R.string.export_share))
        }
    }
}

@Composable
private fun FailedContent(message: String, onRetry: () -> Unit, onDismiss: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(28.dp))
        Text(stringResource(R.string.export_failed_title), style = MaterialTheme.typography.titleLarge)
    }
    if (message.isNotBlank()) {
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) }
        Button(onClick = onRetry) { Text(stringResource(R.string.export_try_again)) }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall)
}

private const val DEFAULT_LIMIT_MB = 50
private const val MAX_LIMIT_DIGITS = 4

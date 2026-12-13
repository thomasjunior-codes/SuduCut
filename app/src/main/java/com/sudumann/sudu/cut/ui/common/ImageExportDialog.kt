package com.sudumann.sudu.cut.ui.common

import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import com.sudumann.sudu.cut.domain.model.ImageExportSettings
import com.sudumann.sudu.cut.domain.model.ImageFormat
import com.sudumann.sudu.cut.ui.theme.AccentTeal
import com.sudumann.sudu.cut.ui.theme.ErrorRed
import com.sudumann.sudu.cut.ui.theme.SurfaceCard

/** Where a picture export stands; shared by the photo and the collage editor. */
sealed interface ImageExportState {
    data object Idle : ImageExportState
    data object Running : ImageExportState
    data class Done(
        val uri: String,
        val fileName: String,
        val sizeBytes: Long,
        val width: Int,
        val height: Int,
        /** The picture had to be made smaller (not only lower quality) to fit the limit. */
        val shrunk: Boolean,
        /** False if a size limit was set and could not be met. */
        val fitsLimit: Boolean,
        val limitKb: Int,
        val mimeType: String,
    ) : ImageExportState
    data class Failed(val message: String) : ImageExportState
}

/**
 * The picture export sheet: format, quality, size, and an optional file-size limit; then a
 * spinner while it saves, then Share / View. While saving it cannot be dismissed by accident.
 *
 * @param edgeChoices longest-side options in pixels; 0 means "the picture's own size"
 * @param outputSize the size the current settings will produce, if known
 */
@Composable
fun ImageExportDialog(
    settings: ImageExportSettings,
    state: ImageExportState,
    edgeChoices: List<Int>,
    outputSize: Pair<Int, Int>?,
    onSettings: (ImageExportSettings) -> Unit,
    onStart: () -> Unit,
    onCancelExport: () -> Unit,
    onDismiss: () -> Unit,
) {
    val running = state is ImageExportState.Running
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
                when (state) {
                    ImageExportState.Idle -> SettingsContent(
                        settings = settings,
                        edgeChoices = edgeChoices,
                        outputSize = outputSize,
                        onSettings = onSettings,
                        onStart = onStart,
                        onDismiss = onDismiss,
                    )
                    ImageExportState.Running -> RunningContent(onCancelExport)
                    is ImageExportState.Done -> DoneContent(state, onDismiss)
                    is ImageExportState.Failed -> FailedContent(state.message, onStart, onDismiss)
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------ settings

@Composable
private fun SettingsContent(
    settings: ImageExportSettings,
    edgeChoices: List<Int>,
    outputSize: Pair<Int, Int>?,
    onSettings: (ImageExportSettings) -> Unit,
    onStart: () -> Unit,
    onDismiss: () -> Unit,
) {
    Text(stringResource(R.string.image_export_title), style = MaterialTheme.typography.titleLarge)

    SectionLabel(stringResource(R.string.image_export_format))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ImageFormat.entries.forEach { format ->
            FilterChip(
                selected = settings.format == format,
                onClick = { onSettings(settings.copy(format = format)) },
                label = { Text(format.label) },
            )
        }
    }

    if (settings.format.isLossy) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionLabel(stringResource(R.string.image_export_quality))
            Text(
                stringResource(R.string.image_export_quality_value, settings.quality),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = settings.quality.toFloat(),
            onValueChange = { onSettings(settings.copy(quality = it.toInt().coerceIn(MIN_QUALITY, 100))) },
            valueRange = MIN_QUALITY.toFloat()..100f,
        )
    }

    SectionLabel(stringResource(R.string.image_export_size))
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        edgeChoices.forEach { edge ->
            FilterChip(
                selected = settings.maxEdgePx == edge,
                onClick = { onSettings(settings.copy(maxEdgePx = edge)) },
                label = {
                    Text(
                        if (edge == 0) stringResource(R.string.image_export_original)
                        else stringResource(R.string.image_export_px, edge),
                    )
                },
            )
        }
    }
    if (outputSize != null) {
        Text(
            stringResource(R.string.image_export_result_size, outputSize.first, outputSize.second),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SizeLimitRow(settings = settings, onSettings = onSettings)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        Button(onClick = onStart, modifier = Modifier.padding(start = 8.dp)) {
            Text(stringResource(R.string.image_export_start))
        }
    }
}

@Composable
private fun SizeLimitRow(settings: ImageExportSettings, onSettings: (ImageExportSettings) -> Unit) {
    val initialKb = settings.maxSizeKb
    var limitOn by remember { mutableStateOf(initialKb > 0) }
    var useMb by remember { mutableStateOf(initialKb >= KB_PER_MB && initialKb % KB_PER_MB == 0) }
    var text by remember {
        mutableStateOf(
            when {
                initialKb <= 0 -> ""
                initialKb >= KB_PER_MB && initialKb % KB_PER_MB == 0 -> (initialKb / KB_PER_MB).toString()
                else -> initialKb.toString()
            },
        )
    }

    fun publish(on: Boolean = limitOn, value: String = text, mb: Boolean = useMb) {
        val number = value.toIntOrNull() ?: 0
        onSettings(settings.copy(maxSizeKb = if (on) number * (if (mb) KB_PER_MB else 1) else 0))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        SectionLabel(stringResource(R.string.image_export_limit))
        Switch(
            checked = limitOn,
            onCheckedChange = { on ->
                limitOn = on
                if (on && text.isEmpty()) {
                    text = DEFAULT_LIMIT_KB.toString()
                    useMb = false
                }
                publish(on = on)
            },
        )
    }
    if (limitOn) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { raw ->
                    text = raw.filter(Char::isDigit).take(MAX_LIMIT_DIGITS)
                    publish(value = text)
                },
                label = { Text(stringResource(R.string.image_export_limit_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            FilterChip(
                selected = !useMb,
                onClick = { useMb = false; publish(mb = false) },
                label = { Text(stringResource(R.string.image_export_unit_kb)) },
            )
            FilterChip(
                selected = useMb,
                onClick = { useMb = true; publish(mb = true) },
                label = { Text(stringResource(R.string.image_export_unit_mb)) },
            )
        }
        Text(
            stringResource(
                if (settings.format.isLossy) R.string.image_export_limit_hint else R.string.image_export_limit_hint_png,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ------------------------------------------------------------------------------ running

@Composable
private fun RunningContent(onCancelExport: () -> Unit) {
    Text(stringResource(R.string.image_export_title), style = MaterialTheme.typography.titleLarge)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
        Text(stringResource(R.string.image_export_running), style = MaterialTheme.typography.titleMedium)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onCancelExport) { Text(stringResource(R.string.action_cancel)) }
    }
}

// ------------------------------------------------------------------------------ done / failed

@Composable
private fun DoneContent(done: ImageExportState.Done, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val size = Formatter.formatShortFileSize(context, done.sizeBytes)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = AccentTeal, modifier = Modifier.size(28.dp))
        Text(stringResource(R.string.image_export_done_title), style = MaterialTheme.typography.titleLarge)
    }
    Text(
        stringResource(R.string.image_export_done_detail, done.fileName, size, done.width, done.height),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (done.limitKb > 0) {
        if (done.fitsLimit) {
            if (done.shrunk) {
                Text(
                    stringResource(R.string.image_export_done_shrunk, done.width, done.height),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Text(
                stringResource(
                    R.string.image_export_not_fit,
                    Formatter.formatShortFileSize(context, done.limitKb * 1024L),
                    size,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = ErrorRed,
            )
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) }
        OutlinedButton(onClick = { viewMedia(context, Uri.parse(done.uri), done.mimeType) }) {
            Text(stringResource(R.string.export_view))
        }
        Button(onClick = { shareMedia(context, Uri.parse(done.uri), done.mimeType) }) {
            Text(stringResource(R.string.export_share))
        }
    }
}

@Composable
private fun FailedContent(message: String, onRetry: () -> Unit, onDismiss: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(28.dp))
        Text(stringResource(R.string.image_export_failed_title), style = MaterialTheme.typography.titleLarge)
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

private const val KB_PER_MB = 1024
private const val DEFAULT_LIMIT_KB = 500
private const val MAX_LIMIT_DIGITS = 5
private const val MIN_QUALITY = 30

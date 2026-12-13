package com.sudumann.sudu.cut.ui.collage

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.domain.model.CollageProject
import com.sudumann.sudu.cut.domain.model.CollageRatio
import com.sudumann.sudu.cut.ui.editor.BackgroundColors
import com.sudumann.sudu.cut.ui.editor.ColorDot
import com.sudumann.sudu.cut.ui.editor.LabeledSlider
import com.sudumann.sudu.cut.ui.theme.Coral
import com.sudumann.sudu.cut.ui.theme.Outline
import com.sudumann.sudu.cut.ui.theme.SurfaceHighest
import kotlin.math.roundToInt

/** The strip of controls under the collage: one panel per tab. */
@Composable
fun CollagePanel(
    tab: CollageTab,
    project: CollageProject,
    vm: CollageEditorViewModel,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(PANEL_HEIGHT)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        when (tab) {
            CollageTab.LAYOUT -> LayoutPanel(project, vm)
            CollageTab.RATIO -> RatioPanel(project, vm)
            CollageTab.SPACING -> SpacingPanel(project, vm)
            CollageTab.BACKGROUND -> BackgroundPanel(project, vm)
        }
    }
}

private val PANEL_HEIGHT = 132.dp

@Composable
private fun LayoutPanel(project: CollageProject, vm: CollageEditorViewModel) {
    val layouts = vm.layouts()
    val current = com.sudumann.sudu.cut.domain.collage.CollageLayouts.find(project.photos.size, project.layoutId).id
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        items(layouts, key = { it.id }) { layout ->
            val selected = layout.id == current
            val shape = RoundedCornerShape(10.dp)
            val description = stringResource(R.string.collage_layout_desc, layouts.indexOf(layout) + 1)
            Canvas(
                modifier = Modifier
                    .size(84.dp)
                    .clip(shape)
                    .background(SurfaceHighest)
                    .border(BorderStroke(if (selected) 2.5.dp else 1.dp, if (selected) Coral else Outline), shape)
                    .clickable { vm.setLayout(layout.id) }
                    .semantics { contentDescription = description },
            ) {
                val inset = 8.dp.toPx()
                val gap = 1.5.dp.toPx()
                val areaW = size.width - 2 * inset
                val areaH = size.height - 2 * inset
                layout.cells.forEach { cell ->
                    drawRect(
                        color = if (selected) Coral else Color(0xFFB0B0B0),
                        topLeft = Offset(inset + cell.left * areaW + gap, inset + cell.top * areaH + gap),
                        size = Size(
                            (cell.right - cell.left) * areaW - 2 * gap,
                            (cell.bottom - cell.top) * areaH - 2 * gap,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun RatioPanel(project: CollageProject, vm: CollageEditorViewModel) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CollageRatio.entries.forEach { ratio ->
            FilterChip(
                selected = project.ratio == ratio,
                onClick = { vm.setRatio(ratio) },
                label = { Text(ratio.label) },
            )
        }
    }
}

@Composable
private fun SpacingPanel(project: CollageProject, vm: CollageEditorViewModel) {
    Column(Modifier.fillMaxWidth()) {
        FractionSlider(R.string.collage_border, project.border, CollageProject.MAX_BORDER, vm::setBorderLive, vm)
        FractionSlider(R.string.collage_spacing, project.spacing, CollageProject.MAX_SPACING, vm::setSpacingLive, vm)
        FractionSlider(
            R.string.collage_corners, project.cornerRadius, CollageProject.MAX_CORNER_RADIUS, vm::setCornerRadiusLive, vm,
        )
    }
}

/** A slider whose 0..100% runs over 0..[max] of the canvas short side. */
@Composable
private fun FractionSlider(
    label: Int,
    value: Float,
    max: Float,
    onChange: (Float) -> Unit,
    vm: CollageEditorViewModel,
) {
    LabeledSlider(
        label = stringResource(label),
        valueText = "${(value / max * 100).roundToInt()}%",
        value = value,
        range = 0f..max,
        onChange = onChange,
        onFinished = vm::commitLive,
    )
}

@Composable
private fun BackgroundPanel(project: CollageProject, vm: CollageEditorViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.collage_background_color),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(BackgroundColors) { color ->
                ColorDot(color, project.backgroundArgb == color) { vm.setBackground(color) }
            }
        }
    }
}

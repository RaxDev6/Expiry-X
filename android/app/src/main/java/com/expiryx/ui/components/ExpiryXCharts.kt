package com.expiryx.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.expiryx.ui.theme.Spacing

data class ChartBarItem(val label: String, val value: Float, val color: Color? = null)

@Composable
fun SimpleBarChart(
    items: List<ChartBarItem>,
    modifier: Modifier = Modifier,
    barColor: Color = MaterialTheme.colorScheme.primary
) {
    if (items.isEmpty()) return
    val maxVal = (items.maxOfOrNull { it.value } ?: 1f).coerceAtLeast(1f)
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Column(modifier = modifier.fillMaxWidth()) {
        items.forEach { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(0.32f),
                    maxLines = 1
                )
                Canvas(
                    modifier = Modifier
                        .weight(0.53f)
                        .height(10.dp)
                ) {
                    val radius = CornerRadius(size.height / 2, size.height / 2)
                    drawRoundRect(color = trackColor, size = size, cornerRadius = radius)
                    val fraction = (item.value / maxVal).coerceIn(0f, 1f)
                    if (fraction > 0f) {
                        drawRoundRect(
                            color = item.color ?: barColor,
                            topLeft = Offset.Zero,
                            size = Size(width = size.width * fraction, height = size.height),
                            cornerRadius = radius
                        )
                    }
                }
                Text(
                    text = if (item.value % 1f == 0f) item.value.toInt().toString() else "%.1f".format(item.value),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.weight(0.15f)
                )
            }
        }
        Spacer(Modifier.height(Spacing.xs))
    }
}

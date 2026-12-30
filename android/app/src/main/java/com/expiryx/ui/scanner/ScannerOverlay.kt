package com.expiryx.ui.scanner

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.expiryx.scanner.ScannerCaptureMode

@Composable
fun ScannerViewfinderOverlay(
    mode: ScannerCaptureMode,
    isLocked: Boolean,
    isProcessing: Boolean,
    modifier: Modifier = Modifier
) {
    val frameColor by animateColorAsState(
        targetValue = when {
            isLocked -> Color(0xFF34D399)
            isProcessing -> Color(0xFF5EC2B2)
            else -> Color.White.copy(alpha = 0.92f)
        },
        animationSpec = tween(260),
        label = "scannerFrameColor"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "scanLine")
    val scanProgress by infiniteTransition.animateFloat(
        initialValue = 0.06f,
        targetValue = 0.94f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scanProgress"
    )

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    ) {
        val boxWidthRatio = when (mode) {
            ScannerCaptureMode.BARCODE -> 0.82f
            ScannerCaptureMode.LABEL -> 0.88f
            ScannerCaptureMode.AUTO -> 0.84f
        }
        val boxHeightRatio = when (mode) {
            ScannerCaptureMode.BARCODE -> 0.23f
            ScannerCaptureMode.LABEL -> 0.36f
            ScannerCaptureMode.AUTO -> 0.34f
        }

        val frameWidth = size.width * boxWidthRatio
        val frameHeight = (size.height * boxHeightRatio).coerceAtMost(frameWidth * 0.95f)
        val left = (size.width - frameWidth) / 2f
        val top = (size.height - frameHeight) / 2f - size.height * 0.05f
        val cornerRadius = 22.dp.toPx()

        // Dimmed scrim outside the viewfinder
        drawRect(color = Color.Black.copy(alpha = 0.56f))

        // Clear rounded cutout
        drawRoundRect(
            color = Color.Transparent,
            topLeft = Offset(left, top),
            size = Size(frameWidth, frameHeight),
            cornerRadius = CornerRadius(cornerRadius, cornerRadius),
            blendMode = BlendMode.Clear
        )

        // Subtle outer border hairline
        drawRoundRect(
            color = Color.White.copy(alpha = 0.22f),
            topLeft = Offset(left, top),
            size = Size(frameWidth, frameHeight),
            cornerRadius = CornerRadius(cornerRadius, cornerRadius),
            style = Stroke(width = 1.dp.toPx())
        )

        // Animated laser line while scanning
        if (!isLocked) {
            val lineY = top + frameHeight * scanProgress
            val inset = 16.dp.toPx()
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0xFF5EC2B2).copy(alpha = 0.85f),
                        Color.Transparent
                    ),
                    startX = left + inset,
                    endX = left + frameWidth - inset
                ),
                start = Offset(left + inset, lineY),
                end = Offset(left + frameWidth - inset, lineY),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Crisp rounded corner brackets
        val strokePx = 4.dp.toPx()
        val bracketLen = 30.dp.toPx()
        val r = cornerRadius

        // Top-left
        drawArc(
            color = frameColor,
            startAngle = 180f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(left, top),
            size = Size(r * 2, r * 2),
            style = Stroke(strokePx, cap = StrokeCap.Round)
        )
        drawLine(frameColor, Offset(left + r, top), Offset(left + r + bracketLen, top), strokePx, StrokeCap.Round)
        drawLine(frameColor, Offset(left, top + r), Offset(left, top + r + bracketLen), strokePx, StrokeCap.Round)

        // Top-right
        drawArc(
            color = frameColor,
            startAngle = 270f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(left + frameWidth - r * 2, top),
            size = Size(r * 2, r * 2),
            style = Stroke(strokePx, cap = StrokeCap.Round)
        )
        drawLine(frameColor, Offset(left + frameWidth - r - bracketLen, top), Offset(left + frameWidth - r, top), strokePx, StrokeCap.Round)
        drawLine(frameColor, Offset(left + frameWidth, top + r), Offset(left + frameWidth, top + r + bracketLen), strokePx, StrokeCap.Round)

        // Bottom-left
        drawArc(
            color = frameColor,
            startAngle = 90f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(left, top + frameHeight - r * 2),
            size = Size(r * 2, r * 2),
            style = Stroke(strokePx, cap = StrokeCap.Round)
        )
        drawLine(frameColor, Offset(left + r, top + frameHeight), Offset(left + r + bracketLen, top + frameHeight), strokePx, StrokeCap.Round)
        drawLine(frameColor, Offset(left, top + frameHeight - r - bracketLen), Offset(left, top + frameHeight - r), strokePx, StrokeCap.Round)

        // Bottom-right
        drawArc(
            color = frameColor,
            startAngle = 0f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(left + frameWidth - r * 2, top + frameHeight - r * 2),
            size = Size(r * 2, r * 2),
            style = Stroke(strokePx, cap = StrokeCap.Round)
        )
        drawLine(frameColor, Offset(left + frameWidth - r - bracketLen, top + frameHeight), Offset(left + frameWidth - r, top + frameHeight), strokePx, StrokeCap.Round)
        drawLine(frameColor, Offset(left + frameWidth, top + frameHeight - r - bracketLen), Offset(left + frameWidth, top + frameHeight - r), strokePx, StrokeCap.Round)
    }
}

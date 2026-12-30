package com.expiryx.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.expiryx.ui.theme.LocalIsDarkTheme

/**
 * Official Google Identity-compliant "Sign in with Google" / "Continue with Google" button.
 * Supports light and dark themes per Google Branding Guidelines with the multicolor G mark.
 */
@Composable
fun OfficialGoogleSignInButton(
    text: String = "Continue with Google",
    loading: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val containerColor = if (isDark) Color(0xFF131314) else Color(0xFFFFFFFF)
    val contentColor = if (isDark) Color(0xFFE3E3E3) else Color(0xFF1F1F1F)
    val borderColor = if (isDark) Color(0xFF8E918F) else Color(0xFF747775)

    Surface(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = RoundedCornerShape(24.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = contentColor
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "Connecting to Google...",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = contentColor
                )
            } else {
                GoogleGLogo(modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    text = text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.25.sp,
                    color = contentColor
                )
            }
        }
    }
}

@Composable
private fun GoogleGLogo(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sx = size.width / 48f
        val sy = size.height / 48f
        scale(sx, sy, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            // Red arc (top)
            val red = Path().apply {
                moveTo(24f, 9.5f)
                cubicTo(27.54f, 9.5f, 30.71f, 10.72f, 33.21f, 13.1f)
                lineTo(40.06f, 6.25f)
                cubicTo(35.9f, 2.38f, 30.47f, 0f, 24f, 0f)
                cubicTo(14.62f, 0f, 6.51f, 5.38f, 2.56f, 13.22f)
                lineTo(10.54f, 19.41f)
                cubicTo(12.43f, 13.72f, 17.74f, 9.5f, 24f, 9.5f)
                close()
            }
            drawPath(red, color = Color(0xFFEA4335))

            // Blue bar & right arc
            val blue = Path().apply {
                moveTo(46.98f, 24.55f)
                cubicTo(46.98f, 22.98f, 46.83f, 21.46f, 46.6f, 20f)
                lineTo(24f, 20f)
                lineTo(24f, 29.02f)
                lineTo(36.94f, 29.02f)
                cubicTo(36.36f, 31.98f, 34.68f, 34.5f, 32.16f, 36.2f)
                lineTo(39.89f, 42.2f)
                cubicTo(44.4f, 38.02f, 46.98f, 31.84f, 46.98f, 24.55f)
                close()
            }
            drawPath(blue, color = Color(0xFF4285F4))

            // Yellow arc (left)
            val yellow = Path().apply {
                moveTo(10.53f, 28.59f)
                cubicTo(10.05f, 27.14f, 9.77f, 25.6f, 9.77f, 24f)
                cubicTo(9.77f, 22.4f, 10.04f, 20.86f, 10.53f, 19.41f)
                lineTo(2.55f, 13.22f)
                cubicTo(0.92f, 16.46f, 0f, 20.12f, 0f, 24f)
                cubicTo(0f, 27.88f, 0.92f, 31.54f, 2.56f, 34.78f)
                lineTo(10.53f, 28.59f)
                close()
            }
            drawPath(yellow, color = Color(0xFFFBBC05))

            // Green arc (bottom)
            val green = Path().apply {
                moveTo(24f, 48f)
                cubicTo(30.48f, 48f, 35.93f, 45.87f, 39.89f, 42.19f)
                lineTo(32.16f, 36.19f)
                cubicTo(30.01f, 37.64f, 27.24f, 38.49f, 24f, 38.49f)
                cubicTo(17.74f, 38.49f, 12.43f, 34.27f, 10.53f, 28.58f)
                lineTo(2.55f, 34.77f)
                cubicTo(6.51f, 42.62f, 14.62f, 48f, 24f, 48f)
                close()
            }
            drawPath(green, color = Color(0xFF34A853))
        }
    }
}

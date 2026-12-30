package com.expiryx.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.expiryx.ui.theme.LocalIsDarkTheme
import com.expiryx.ui.theme.StatusExpiredBg
import com.expiryx.ui.theme.StatusExpiredBgDark
import com.expiryx.ui.theme.StatusExpiredFg
import com.expiryx.ui.theme.StatusExpiredFgDark
import com.expiryx.ui.theme.StatusFreshBg
import com.expiryx.ui.theme.StatusFreshBgDark
import com.expiryx.ui.theme.StatusFreshFg
import com.expiryx.ui.theme.StatusFreshFgDark
import com.expiryx.ui.theme.StatusSoonBg
import com.expiryx.ui.theme.StatusSoonBgDark
import com.expiryx.ui.theme.StatusSoonFg
import com.expiryx.ui.theme.StatusSoonFgDark
import com.expiryx.ui.theme.StatusTodayBg
import com.expiryx.ui.theme.StatusTodayBgDark
import com.expiryx.ui.theme.StatusTodayFg
import com.expiryx.ui.theme.StatusTodayFgDark

@Composable
fun ExpiryStatusBadge(status: String, modifier: Modifier = Modifier) {
    val isDark = LocalIsDarkTheme.current
    val (label, fg, bg) = when (status.lowercase()) {
        "fresh" -> Triple("Fresh", if (isDark) StatusFreshFgDark else StatusFreshFg, if (isDark) StatusFreshBgDark else StatusFreshBg)
        "expiring_soon" -> Triple("Expiring soon", if (isDark) StatusSoonFgDark else StatusSoonFg, if (isDark) StatusSoonBgDark else StatusSoonBg)
        "expiring_today" -> Triple("Today", if (isDark) StatusTodayFgDark else StatusTodayFg, if (isDark) StatusTodayBgDark else StatusTodayBg)
        "expired" -> Triple("Expired", if (isDark) StatusExpiredFgDark else StatusExpiredFg, if (isDark) StatusExpiredBgDark else StatusExpiredBg)
        else -> Triple(status.replace("_", " ").replaceFirstChar { it.uppercase() }, MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceVariant)
    }
    StatusPill(label = label, fg = fg, bg = bg, modifier = modifier)
}

@Composable
fun StatusPill(
    label: String,
    fg: Color,
    bg: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg
        )
    }
}

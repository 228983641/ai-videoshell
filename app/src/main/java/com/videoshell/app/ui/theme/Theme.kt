package com.videoshell.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Apple TV+ / Infuse / Netflix 级影院暗黑设计令牌
val CinemaObsidian = Color(0xFF08090C)
val CinemaCard = Color(0xFF12141A)
val CinemaElevated = Color(0xFF1B1E28)
val CinemaCoral = Color(0xFFFF3B5C)
val CinemaAmber = Color(0xFFF5A623)
val CinemaWhite = Color(0xFFF7F8FA)
val CinemaSilver = Color(0xFF8B92A0)
val CinemaHairline = Color(0x14FFFFFF)

// 兼容旧引用别名
val CinemaBgDeep = CinemaObsidian
val CinemaSurfaceCard = CinemaCard
val CinemaSurfaceElevated = CinemaElevated
val CinemaAccentBlue = CinemaCoral
val CinemaAccentCyan = CinemaAmber
val CinemaTextPrimary = CinemaWhite
val CinemaTextSecondary = CinemaSilver

private val CinemaDarkColors = darkColorScheme(
    primary = CinemaCoral,
    onPrimary = Color.White,
    secondary = CinemaAmber,
    onSecondary = Color(0xFF1A1200),
    background = CinemaObsidian,
    onBackground = CinemaWhite,
    surface = CinemaCard,
    onSurface = CinemaWhite,
    surfaceVariant = CinemaElevated,
    onSurfaceVariant = CinemaSilver,
    outline = Color(0x26FFFFFF),
    error = Color(0xFFFF4D4F)
)

@Composable
fun WebVideoShellTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CinemaDarkColors,
        content = content
    )
}

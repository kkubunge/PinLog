package com.kkubunge.pinlog.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 따뜻한 여행 일러스트 아틀라스 컬러 팔레트
val CoralPin = Color(0xFFE76F51)
val DeepTeal = Color(0xFF1F6E65)
val MintVisited = Color(0xFF43AA8B)
val WarmSand = Color(0xFFF7F4EC)
val PaperCream = Color(0xFFFFFDF8)
val SeaMist = Color(0xFFDCEEF3)
val DeepNavy = Color(0xFF13293D)

private val LightColors = lightColorScheme(
    primary = DeepTeal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD2EFE9),
    onPrimaryContainer = Color(0xFF0A332E),
    secondary = CoralPin,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE2DA),
    onSecondaryContainer = Color(0xFF5D1F10),
    tertiary = Color(0xFF3D5A80),
    background = WarmSand,
    onBackground = Color(0xFF1B242B),
    surface = PaperCream,
    onSurface = Color(0xFF1B242B),
    surfaceVariant = Color(0xFFEDE8DC),
    onSurfaceVariant = Color(0xFF58646E),
    outlineVariant = Color(0xFFD7D0C2),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF66D1C1),
    onPrimary = Color(0xFF003730),
    primaryContainer = Color(0xFF154F47),
    onPrimaryContainer = Color(0xFFBCEEE5),
    secondary = Color(0xFFFF8F75),
    onSecondary = Color(0xFF4F170A),
    secondaryContainer = Color(0xFF6E2918),
    onSecondaryContainer = Color(0xFFFFDAD1),
    background = Color(0xFF101920),
    onBackground = Color(0xFFE8EEF2),
    surface = Color(0xFF16212A),
    onSurface = Color(0xFFE8EEF2),
    surfaceVariant = Color(0xFF22313D),
    onSurfaceVariant = Color(0xFFA9B7C2),
    outlineVariant = Color(0xFF314351),
)

@Composable
fun PinLogTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}

package com.vmapps.stream.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class VmThemeVariant(val key: String, val swatch: Color, val isDark: Boolean) {
    MIDNIGHT_CYAN("MIDNIGHT_CYAN", Color(0xFF38BDF8), true),
    AMOLED_BLACK("AMOLED_BLACK", Color(0xFF22D3EE), true),
    EMERALD("EMERALD", Color(0xFF34D399), true),
    ROYAL_VIOLET("ROYAL_VIOLET", Color(0xFFA78BFA), true),
    DAYLIGHT("DAYLIGHT", Color(0xFF0284C7), false);

    companion object {
        fun fromKey(key: String?): VmThemeVariant =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: MIDNIGHT_CYAN
    }
}

private val MidnightCyanColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF062033),
    primaryContainer = Color(0xFF0C3B59),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = Color(0xFF2DD4BF),
    onSecondary = Color(0xFF052E2B),
    secondaryContainer = Color(0xFF134E4A),
    onSecondaryContainer = Color(0xFF99F6E4),
    tertiary = Color(0xFF34D399),
    background = Color(0xFF090E16),
    surface = Color(0xFF111824),
    surfaceVariant = Color(0xFF192231),
    surfaceContainerLowest = Color(0xFF060A10),
    surfaceContainerLow = Color(0xFF0E1420),
    surfaceContainer = Color(0xFF131B29),
    surfaceContainerHigh = Color(0xFF182233),
    surfaceContainerHighest = Color(0xFF1F2B3F),
    onBackground = Color(0xFFF1F5F9),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
    outlineVariant = Color(0xFF212D3F),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFECACA)
)

private val AmoledBlackColors = darkColorScheme(
    primary = Color(0xFF22D3EE),
    onPrimary = Color(0xFF002026),
    primaryContainer = Color(0xFF083344),
    onPrimaryContainer = Color(0xFFCFFAFE),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF041F30),
    secondaryContainer = Color(0xFF0B253A),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = Color(0xFF34D399),
    background = Color(0xFF000000),
    surface = Color(0xFF0A0D12),
    surfaceVariant = Color(0xFF141923),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF080A0E),
    surfaceContainer = Color(0xFF0E1219),
    surfaceContainerHigh = Color(0xFF141923),
    surfaceContainerHighest = Color(0xFF1B2230),
    onBackground = Color(0xFFF8FAFC),
    onSurface = Color(0xFFF8FAFC),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF27303F),
    outlineVariant = Color(0xFF1B2230),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFECACA)
)

private val EmeraldColors = darkColorScheme(
    primary = Color(0xFF34D399),
    onPrimary = Color(0xFF032318),
    primaryContainer = Color(0xFF064E3B),
    onPrimaryContainer = Color(0xFFA7F3D0),
    secondary = Color(0xFF2DD4BF),
    onSecondary = Color(0xFF052E2B),
    secondaryContainer = Color(0xFF115E59),
    onSecondaryContainer = Color(0xFF99F6E4),
    tertiary = Color(0xFF38BDF8),
    background = Color(0xFF07110E),
    surface = Color(0xFF0E1B17),
    surfaceVariant = Color(0xFF152721),
    surfaceContainerLowest = Color(0xFF040A08),
    surfaceContainerLow = Color(0xFF0B1612),
    surfaceContainer = Color(0xFF10201A),
    surfaceContainerHigh = Color(0xFF162A23),
    surfaceContainerHighest = Color(0xFF1D362D),
    onBackground = Color(0xFFECFDF5),
    onSurface = Color(0xFFECFDF5),
    onSurfaceVariant = Color(0xFF8FAEA3),
    outline = Color(0xFF254137),
    outlineVariant = Color(0xFF1A3129),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFECACA)
)

private val RoyalVioletColors = darkColorScheme(
    primary = Color(0xFFA78BFA),
    onPrimary = Color(0xFF1F103D),
    primaryContainer = Color(0xFF3B2472),
    onPrimaryContainer = Color(0xFFEDE9FE),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF062033),
    secondaryContainer = Color(0xFF1E3A5F),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = Color(0xFFF472B6),
    background = Color(0xFF0C0A18),
    surface = Color(0xFF151226),
    surfaceVariant = Color(0xFF1F1A36),
    surfaceContainerLowest = Color(0xFF070510),
    surfaceContainerLow = Color(0xFF110E20),
    surfaceContainer = Color(0xFF18142C),
    surfaceContainerHigh = Color(0xFF201A39),
    surfaceContainerHighest = Color(0xFF2A2249),
    onBackground = Color(0xFFF5F3FF),
    onSurface = Color(0xFFF5F3FF),
    onSurfaceVariant = Color(0xFFA69EC4),
    outline = Color(0xFF352E54),
    outlineVariant = Color(0xFF262040),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFECACA)
)

private val DaylightColors = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = Color(0xFF0D9488),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF134E4A),
    tertiary = Color(0xFF059669),
    background = Color(0xFFF4F7FB),
    surface = Color.White,
    surfaceVariant = Color(0xFFE8EEF6),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FAFD),
    surfaceContainer = Color(0xFFF1F5FA),
    surfaceContainerHigh = Color(0xFFEBF0F7),
    surfaceContainerHighest = Color(0xFFE2E9F2),
    onBackground = Color(0xFF0F172A),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0)
)

private val VmShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun VmStreamTheme(
    themeVariantKey: String = "MIDNIGHT_CYAN",
    content: @Composable () -> Unit
) {
    val variant = VmThemeVariant.fromKey(themeVariantKey)
    val scheme = when (variant) {
        VmThemeVariant.DAYLIGHT -> DaylightColors
        VmThemeVariant.AMOLED_BLACK -> AmoledBlackColors
        VmThemeVariant.EMERALD -> EmeraldColors
        VmThemeVariant.ROYAL_VIOLET -> RoyalVioletColors
        VmThemeVariant.MIDNIGHT_CYAN -> MidnightCyanColors
    }
    MaterialTheme(
        colorScheme = scheme,
        shapes = VmShapes,
        content = content
    )
}

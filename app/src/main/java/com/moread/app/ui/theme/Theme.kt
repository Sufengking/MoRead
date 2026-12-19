package com.moread.app.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.moread.app.core.model.ReaderThemePreset

// Finn阅 主色调：青黛松烟 + 宣纸米白 + 朱砂书签
val InkTeal = Color(0xFF1F3A3D)
val InkTealLight = Color(0xFF335B5F)
val VermilionAccent = Color(0xFFC65D3B)
val ParchmentBg = Color(0xFFF6F1E7)
val ParchmentSurface = Color(0xFFEDE5D5)
val ParchmentCard = Color(0xFFFFFCF6)
val CharcoalInk = Color(0xFF23211E)
val MutedInk = Color(0xFF6B655B)

private val MoReadLightColors = lightColorScheme(
    primary = InkTeal,
    onPrimary = Color(0xFFF8F4EC),
    primaryContainer = Color(0xFFD6E4E3),
    onPrimaryContainer = Color(0xFF122628),
    secondary = VermilionAccent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF6DFD5),
    onSecondaryContainer = Color(0xFF4A1B0C),
    background = ParchmentBg,
    onBackground = CharcoalInk,
    surface = ParchmentBg,
    onSurface = CharcoalInk,
    surfaceVariant = ParchmentSurface,
    onSurfaceVariant = MutedInk,
    outline = Color(0xFFCFC5B4)
)

private val MoReadDarkColors = darkColorScheme(
    primary = Color(0xFF8CC4BD),
    onPrimary = Color(0xFF0E2325),
    primaryContainer = Color(0xFF1D3E42),
    onPrimaryContainer = Color(0xFFC8E7E3),
    secondary = Color(0xFFE58C6D),
    onSecondary = Color(0xFF3D1406),
    background = Color(0xFF121416),
    onBackground = Color(0xFFE5E2DC),
    surface = Color(0xFF1A1D20),
    onSurface = Color(0xFFE5E2DC),
    surfaceVariant = Color(0xFF25292E),
    onSurfaceVariant = Color(0xFF9EA4AB),
    outline = Color(0xFF3A4046)
)

/** 转换阅读主题预设为 Compose Color 对象 */
data class ReaderColors(
    val background: Color,
    val surface: Color,
    val text: Color,
    val secondaryText: Color,
    val accent: Color,
    val isDark: Boolean
)

fun ReaderThemePreset.toColors(): ReaderColors = ReaderColors(
    background = Color(backgroundHex),
    surface = Color(surfaceHex),
    text = Color(textHex),
    secondaryText = Color(secondaryTextHex),
    accent = Color(accentHex),
    isDark = isDark
)

@Composable
fun MoReadTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val scheme = if (darkTheme) MoReadDarkColors else MoReadLightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = MoReadTypography,
        content = content
    )
}

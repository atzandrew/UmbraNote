package net.umbranote.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import net.umbranote.data.Accents
import net.umbranote.data.FontChoice
import net.umbranote.data.Prefs
import net.umbranote.data.ThemeMode

@Immutable
data class UmbraColors(
    val editor: Color,
    val list: Color,
    val panel: Color,
    val text: Color,
    val muted: Color,
    val faint: Color,
    val accent: Color,
    val selected: Color,
    val dark: Boolean,
)

@Immutable
data class UmbraType(val family: FontFamily, val size: TextUnit)

val LocalUmbra = staticCompositionLocalOf<UmbraColors> { error("no theme") }
val LocalUmbraType = staticCompositionLocalOf { UmbraType(FontFamily.SansSerif, 17.sp) }

fun palette(mode: ThemeMode, systemDark: Boolean, accent: Color): UmbraColors {
    val m = if (mode == ThemeMode.System) (if (systemDark) ThemeMode.Dark else ThemeMode.Light) else mode
    return when (m) {
        ThemeMode.Light -> UmbraColors(
            editor = Color(0xFFFFFFFF), list = Color(0xFFF4F3F0), panel = Color(0xFFE9E7E2),
            text = Color(0xFF1D1C1A), muted = Color(0xFF8A877F), faint = Color(0x1F000000),
            accent = accent, selected = accent.copy(alpha = 0.22f), dark = false,
        )
        ThemeMode.Sepia -> UmbraColors(
            editor = Color(0xFFF7F0E3), list = Color(0xFFEFE5D2), panel = Color(0xFFE4D8C0),
            text = Color(0xFF3B3024), muted = Color(0xFF8C7B64), faint = Color(0x223B3024),
            accent = accent, selected = accent.copy(alpha = 0.24f), dark = false,
        )
        ThemeMode.Midnight -> UmbraColors(
            editor = Color(0xFF000000), list = Color(0xFF0B0B0E), panel = Color(0xFF141419),
            text = Color(0xFFE8E6E3), muted = Color(0xFF7D7A85), faint = Color(0x22FFFFFF),
            accent = accent, selected = accent.copy(alpha = 0.22f), dark = true,
        )
        else -> UmbraColors(
            editor = Color(0xFF1E1E1F), list = Color(0xFF181819), panel = Color(0xFF111112),
            text = Color(0xFFECEAE6), muted = Color(0xFF8E8B86), faint = Color(0x1FFFFFFF),
            accent = accent, selected = accent.copy(alpha = 0.22f), dark = true,
        )
    }
}

@Composable
fun UmbraTheme(prefs: Prefs, content: @Composable () -> Unit) {
    val c = palette(prefs.theme, isSystemInDarkTheme(), Accents[prefs.accent.coerceIn(Accents.indices)])
    val scheme = if (c.dark) darkColorScheme(
        primary = c.accent, onPrimary = Color.Black, background = c.editor, surface = c.list,
        onSurface = c.text, onBackground = c.text, surfaceContainer = c.list, surfaceContainerHigh = c.panel,
        surfaceContainerLow = c.list, onSurfaceVariant = c.muted, outline = c.muted, outlineVariant = c.faint,
    ) else lightColorScheme(
        primary = c.accent, onPrimary = Color.White, background = c.editor, surface = c.list,
        onSurface = c.text, onBackground = c.text, surfaceContainer = c.list, surfaceContainerHigh = c.panel,
        surfaceContainerLow = c.list, onSurfaceVariant = c.muted, outline = c.muted, outlineVariant = c.faint,
    )
    val family = when (prefs.font) {
        FontChoice.Sans -> FontFamily.SansSerif
        FontChoice.Serif -> FontFamily.Serif
        FontChoice.Mono -> FontFamily.Monospace
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalUmbra provides c,
            LocalUmbraType provides UmbraType(family, prefs.fontSize.sp),
            LocalTextSelectionColors provides TextSelectionColors(c.accent, c.accent.copy(alpha = 0.32f)),
            content = content,
        )
    }
}

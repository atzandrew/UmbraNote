package net.umbranote.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.umbranote.R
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
    // Glass
    val backdrop: Color = editor,
    val glows: List<Color> = listOf(accent.copy(alpha = 0.3f)),
    /** Pane tint over the backdrop. */
    val glass: Color = list,
    /** Near-opaque tint for panes drawn over text (menus, sheets, the format bar). */
    val glassStrong: Color = panel,
    /** The front writing surface: mostly opaque so text reads cleanly. */
    val paper: Color = editor,
    /** Light along the pane edge. */
    val edge: Color = faint,
    /** Top-down sheen inside panes. */
    val sheen: Color = Color.Transparent,
    val shadow: Color = Color(0x55000000),
    /** Destructive actions: delete buttons, the swipe-to-delete strip, error text. */
    val danger: Color = Color(0xFFE5484D),
)

@Immutable
data class UmbraType(val family: FontFamily, val size: TextUnit)

val LocalUmbra = staticCompositionLocalOf<UmbraColors> { error("no theme") }
val LocalUmbraType = staticCompositionLocalOf { UmbraType(FontFamily.Default, 17.sp) }

fun palette(mode: ThemeMode, systemDark: Boolean, accent: Color): UmbraColors {
    val m = if (mode == ThemeMode.System) (if (systemDark) ThemeMode.Dark else ThemeMode.Light) else mode
    return when (m) {
        ThemeMode.Light -> UmbraColors(
            editor = Color(0xFFFFFFFF), list = Color(0xFFF4F3F0), panel = Color(0xFFE9E7E2),
            text = Color(0xFF1D1C1A), muted = Color(0xFF7C7A74), faint = Color(0x1F000000),
            accent = accent, selected = accent.copy(alpha = 0.22f), dark = false,
            backdrop = Color(0xFFE7EAF3),
            glows = listOf(accent.copy(alpha = 0.40f), Color(0x80B9A8FF), Color(0x70FFC9B0)),
            glass = Color(0x73FFFFFF), glassStrong = Color(0xF2FAFAFC), paper = Color(0xEDFFFFFF),
            edge = Color(0xE6FFFFFF), sheen = Color(0x66FFFFFF), shadow = Color(0x332A2F45),
        )
        ThemeMode.Sepia -> UmbraColors(
            editor = Color(0xFFF7F0E3), list = Color(0xFFEFE5D2), panel = Color(0xFFE4D8C0),
            text = Color(0xFF3B3024), muted = Color(0xFF85745C), faint = Color(0x223B3024),
            accent = accent, selected = accent.copy(alpha = 0.24f), dark = false,
            backdrop = Color(0xFFE9DDC6),
            glows = listOf(accent.copy(alpha = 0.40f), Color(0x80E2A66B), Color(0x55A9BD7A)),
            glass = Color(0x80FBF5EA), glassStrong = Color(0xF2F7F0E3), paper = Color(0xEDFAF4E8),
            edge = Color(0xCCFFFBF2), sheen = Color(0x55FFFFFF), shadow = Color(0x3D4A3420),
        )
        ThemeMode.Midnight -> UmbraColors(
            editor = Color(0xFF000000), list = Color(0xFF0B0B0E), panel = Color(0xFF141419),
            text = Color(0xFFE8E6E3), muted = Color(0xFF85828E), faint = Color(0x22FFFFFF),
            accent = accent, selected = accent.copy(alpha = 0.22f), dark = true,
            backdrop = Color(0xFF000000),
            glows = listOf(accent.copy(alpha = 0.16f), Color(0x2E4B3FD0), Color(0x220E8C8C)),
            glass = Color(0x0FFFFFFF), glassStrong = Color(0xF00E0E12), paper = Color(0xF00A0A0D),
            edge = Color(0x24FFFFFF), sheen = Color(0x0CFFFFFF), shadow = Color(0xCC000000),
        )
        else -> UmbraColors(
            editor = Color(0xFF1E1E1F), list = Color(0xFF181819), panel = Color(0xFF111112),
            text = Color(0xFFECEAE6), muted = Color(0xFF9A97A0), faint = Color(0x1FFFFFFF),
            accent = accent, selected = accent.copy(alpha = 0.22f), dark = true,
            backdrop = Color(0xFF0B0F1A),
            glows = listOf(accent.copy(alpha = 0.34f), Color(0x4D5B5BE8), Color(0x3340C8E0)),
            glass = Color(0x14FFFFFF), glassStrong = Color(0xF0181C26), paper = Color(0xEB161A23),
            edge = Color(0x38FFFFFF), sheen = Color(0x12FFFFFF), shadow = Color(0x99000000),
        )
    }
}

@Composable
fun UmbraTheme(prefs: Prefs, content: @Composable () -> Unit) {
    val c = palette(prefs.theme, isSystemInDarkTheme(), Accents[prefs.accent.coerceIn(Accents.indices)])
    val scheme = if (c.dark) darkColorScheme(
        primary = c.accent, onPrimary = Color.Black, background = c.backdrop, surface = c.glassStrong,
        onSurface = c.text, onBackground = c.text, surfaceContainer = c.glassStrong, surfaceContainerHigh = c.glassStrong,
        surfaceContainerLow = c.glassStrong, onSurfaceVariant = c.muted, outline = c.muted, outlineVariant = c.faint,
    ) else lightColorScheme(
        primary = c.accent, onPrimary = Color.White, background = c.backdrop, surface = c.glassStrong,
        onSurface = c.text, onBackground = c.text, surfaceContainer = c.glassStrong, surfaceContainerHigh = c.glassStrong,
        surfaceContainerLow = c.glassStrong, onSurfaceVariant = c.muted, outline = c.muted, outlineVariant = c.faint,
    )
    val family = familyFor(prefs.font)
    val sq = RoundedCornerShape(0.dp)
    val square = Shapes(extraSmall = sq, small = sq, medium = sq, large = sq, extraLarge = sq)
    // The chosen font applies to all text, not only notes: every Material text style uses it.
    MaterialTheme(colorScheme = scheme, shapes = square, typography = typographyIn(family)) {
        CompositionLocalProvider(
            LocalUmbra provides c,
            LocalUmbraType provides UmbraType(family, prefs.fontSize.sp),
            LocalTextSelectionColors provides TextSelectionColors(c.accent, c.accent.copy(alpha = 0.32f)),
            content = content,
        )
    }
}

/** One variable-font file, pinned to a weight. */
private fun varFont(res: Int, weight: Int, italic: Boolean) = Font(
    res, FontWeight(weight), if (italic) FontStyle.Italic else FontStyle.Normal,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

private fun bundled(upright: Int, italic: Int) = FontFamily(
    listOf(300, 400, 500, 600, 700, 800).flatMap { w -> listOf(varFont(upright, w, false), varFont(italic, w, true)) }
)

private val Nunito by lazy { bundled(R.font.nunito, R.font.nunito_italic) }
private val Garamond by lazy { bundled(R.font.eb_garamond, R.font.eb_garamond_italic) }

fun familyFor(choice: FontChoice): FontFamily = when (choice) {
    FontChoice.Nunito -> Nunito
    FontChoice.Garamond -> Garamond
}

private fun typographyIn(f: FontFamily) = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontFamily = f), displayMedium = displayMedium.copy(fontFamily = f),
        displaySmall = displaySmall.copy(fontFamily = f), headlineLarge = headlineLarge.copy(fontFamily = f),
        headlineMedium = headlineMedium.copy(fontFamily = f), headlineSmall = headlineSmall.copy(fontFamily = f),
        titleLarge = titleLarge.copy(fontFamily = f), titleMedium = titleMedium.copy(fontFamily = f),
        titleSmall = titleSmall.copy(fontFamily = f), bodyLarge = bodyLarge.copy(fontFamily = f),
        bodyMedium = bodyMedium.copy(fontFamily = f), bodySmall = bodySmall.copy(fontFamily = f),
        labelLarge = labelLarge.copy(fontFamily = f), labelMedium = labelMedium.copy(fontFamily = f),
        labelSmall = labelSmall.copy(fontFamily = f),
    )
}

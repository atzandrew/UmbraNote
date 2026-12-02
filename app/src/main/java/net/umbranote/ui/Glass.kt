package net.umbranote.ui

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Fine frosted grain, tiled. Made once; drawn at a few percent opacity. */
private val grain: ShaderBrush by lazy {
    val n = 128
    val rnd = java.util.Random(42)
    val px = IntArray(n * n) {
        val v = rnd.nextInt(256)
        android.graphics.Color.argb(255, v, v, v)
    }
    val bmp = android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888)
    ShaderBrush(ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
}

/** The scene behind the glass: a base colour with large, soft colour glows. */
@Composable
fun Backdrop(modifier: Modifier = Modifier) {
    val c = LocalUmbra.current
    Canvas(modifier.fillMaxSize()) {
        drawRect(c.backdrop)
        val w = size.width; val h = size.height; val m = maxOf(w, h)
        // Positions are fixed fractions, so the glows sit still behind panes as they move.
        val spots = listOf(
            Offset(w * 0.12f, h * 0.18f) to m * 0.55f,
            Offset(w * 0.92f, h * 0.30f) to m * 0.50f,
            Offset(w * 0.45f, h * 0.95f) to m * 0.60f,
        )
        spots.forEachIndexed { i, (center, r) ->
            val col = c.glows[i % c.glows.size]
            drawCircle(Brush.radialGradient(listOf(col, col.copy(alpha = 0f)), center, r), r, center)
        }
        drawRect(grain, alpha = if (c.dark) 0.05f else 0.06f, blendMode = BlendMode.Overlay)
    }
}

/**
 * A frosted pane: soft shadow outside the shape, translucent tint, a sheen fading down from the
 * top, and a light edge that is brighter at the top-left, as if lit from above.
 *
 * [strong] uses the near-opaque tint for things drawn over text (menus, sheets, the format bar).
 */
fun Modifier.glass(
    shape: Shape = RectangleShape,
    elevation: Dp = 18.dp,
    strong: Boolean = false,
    /** Overrides the tint, e.g. [UmbraColors.paper] for the front writing surface. */
    fill: Color? = null,
    /** 0..1: extra white light on the top-left corner and edges, to set a pane apart from its neighbour. */
    highlight: Float = 0f,
    /** False for a flat, solid surface: no top sheen and no edge line (grain and shadow stay). */
    lit: Boolean = true,
): Modifier = composed {
    val c = LocalUmbra.current
    this
        .drawBehind {
            if (elevation <= 0.dp) return@drawBehind
            val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawBehind)) }
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                nc.save()
                // Shadow only outside the pane, so it doesn't darken the glass from underneath.
                nc.clipOutPath(path.asAndroidPath())
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = c.shadow.toArgb()
                    maskFilter = BlurMaskFilter(elevation.toPx(), BlurMaskFilter.Blur.NORMAL)
                }
                nc.translate(0f, elevation.toPx() * 0.35f)
                nc.drawPath(path.asAndroidPath(), paint)
                nc.restore()
            }
        }
        .clip(shape)
        .background(fill ?: if (strong) c.glassStrong else c.glass)
        .then(if (lit) Modifier.background(Brush.verticalGradient(0f to c.sheen, 0.35f to Color.Transparent)) else Modifier)
        .drawBehind {
            drawRect(grain, alpha = if (c.dark) 0.035f else 0.05f, blendMode = BlendMode.Overlay)
            if (highlight > 0f) {
                // A soft white glow pooled in the top-left corner.
                val r = minOf(size.width, size.height) * 0.75f
                drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.10f * highlight), Color.Transparent), Offset.Zero, r))
            }
        }
        // Dp 0 would still draw a hairline, so a flat surface skips the border altogether.
        .then(if (!lit) Modifier else Modifier.border(
            if (highlight > 0f) 0.5.dp else 1.dp,
            if (highlight > 0f) Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.60f * highlight),
                0.22f to Color.White.copy(alpha = 0.20f * highlight),
                0.5f to c.edge.copy(alpha = c.edge.alpha * 0.4f),
                1f to c.edge.copy(alpha = c.edge.alpha * 0.5f),
            ) else Brush.linearGradient(listOf(c.edge, c.edge.copy(alpha = c.edge.alpha * 0.25f), c.edge.copy(alpha = c.edge.alpha * 0.5f))),
            shape,
        ))
}

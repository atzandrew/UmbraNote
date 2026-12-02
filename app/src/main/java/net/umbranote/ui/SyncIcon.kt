package net.umbranote.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import net.umbranote.sync.SyncEngine

private enum class SyncLook { Off, Running, Problem, Pending, Done }

/**
 * Small, header-only sync state: a spinning arrow while syncing, a dotted cloud while local changes
 * wait to go up, a solid cloud when everything is on Drive.
 */
@Composable
fun SyncIcon(status: SyncEngine.Status, unsynced: Boolean, onClick: () -> Unit) {
    val c = LocalUmbra.current
    val spin = remember { Animatable(0f) }
    val running = status is SyncEngine.Status.Running
    LaunchedEffect(running) {
        if (running) while (true) {
            spin.snapTo(0f)
            spin.animateTo(-360f, tween(900, easing = LinearEasing))
        } else spin.animateTo(0f)
    }
    val state = when {
        status == SyncEngine.Status.Off -> SyncLook.Off
        running -> SyncLook.Running
        status is SyncEngine.Status.Failed || status == SyncEngine.Status.NeedsSignIn -> SyncLook.Problem
        unsynced -> SyncLook.Pending
        else -> SyncLook.Done
    }
    IconButton(onClick = onClick) {
        AnimatedContent(state, transitionSpec = { scaleIn() + fadeIn() togetherWith scaleOut() + fadeOut() }, label = "syncIcon") { st ->
            when (st) {
                SyncLook.Off -> Icon(Icons.Outlined.CloudOff, "Sync off", tint = c.muted.copy(alpha = 0.5f))
                SyncLook.Running -> Icon(Icons.Outlined.Sync, "Syncing", tint = c.accent, modifier = Modifier.graphicsLayer { rotationZ = spin.value })
                SyncLook.Problem -> Icon(Icons.Outlined.ErrorOutline, "Sync problem", tint = Color(0xFFFF6961))
                SyncLook.Pending -> DottedCloud(c.muted, Modifier.size(24.dp))
                SyncLook.Done -> Icon(Icons.Outlined.CloudDone, "Synced", tint = c.muted)
            }
        }
    }
}

/** Cloud outline drawn with a dashed stroke: "not on Drive yet". */
@Composable
private fun DottedCloud(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 24f
        fun circle(cx: Float, cy: Float, r: Float) = Path().apply {
            addOval(Rect(Offset(cx * u, cy * u), r * u))
        }
        val base = Path().apply {
            addRoundRect(RoundRect(3f * u, 11.5f * u, 21f * u, 19f * u, 3.75f * u, 3.75f * u))
        }
        val cloud = Path().apply {
            op(base, circle(8.5f, 12.5f, 4f), PathOperation.Union)
        }
        val full = Path().apply {
            op(cloud, circle(14f, 10.5f, 5.5f), PathOperation.Union)
        }
        drawPath(
            full, color,
            style = Stroke(
                width = 1.8f * u, cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f * u, 3.1f * u)),
            ),
        )
    }
}

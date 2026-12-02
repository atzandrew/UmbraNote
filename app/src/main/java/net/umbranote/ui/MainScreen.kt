package net.umbranote.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.umbranote.MainViewModel

/** Shared spring for panels: quick, settles with a hint of overshoot. */
fun <T> panelSpring() = spring<T>(dampingRatio = 0.86f, stiffness = 420f)

@Composable
fun MainScreen(vm: MainViewModel) {
    val c = LocalUmbra.current
    val idx by vm.index.collectAsStateWithLifecycle()
    LaunchedEffect(idx) { vm.ensureNotebook(idx) }

    BoxWithConstraints(Modifier.fillMaxSize().background(c.panel)) {
        val wide = maxWidth >= 600.dp
        val listW: Dp = if (wide) min(360.dp, maxWidth * 0.42f) else maxWidth * 0.88f
        val panelW: Dp = min(320.dp, maxWidth * 0.8f)

        // The springs overshoot a little past 0 and 1. Sizes, paddings and corner radii must not go
        // negative (Compose throws), so the raw values only drive transforms; clamped copies drive the rest.
        val listRaw by animateFloatAsState(if (vm.listVisible) 1f else 0f, panelSpring(), label = "list")
        val bookRaw by animateFloatAsState(if (vm.notebooksOpen) 1f else 0f, panelSpring(), label = "books")
        val listP = listRaw.coerceIn(0f, 1f)
        val bookP = bookRaw.coerceAtLeast(0f)

        BackHandler(vm.notebooksOpen) { vm.notebooksOpen = false }
        BackHandler(!vm.notebooksOpen && !vm.listVisible) { vm.showList() }

        // Everything except the notebook panel. Pushed aside and shrunk when that panel opens.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = 1f - 0.08f * bookP
                    scaleX = s; scaleY = s
                    translationX = panelW.toPx() * 0.72f * bookP
                    shape = RoundedCornerShape(28.dp * bookP)
                    clip = bookP > 0.001f
                    shadowElevation = 24.dp.toPx() * bookP
                }
                .background(c.editor),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = if (wide) listW * listP else 0.dp)
                    .graphicsLayer {
                        if (!wide) { val s = 1f - 0.035f * listP; scaleX = s; scaleY = s }
                    },
            ) {
                EditorPane(vm, idx, wide)
            }
            if (!wide && listP > 0.01f) {
                Box(
                    Modifier.fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.32f * listP))
                        .clickable(remember { MutableInteractionSource() }, indication = null) {
                            if (vm.openNoteId != null) vm.listVisible = false
                        }
                )
            }
            if (listP > 0.001f) {
                Box(
                    Modifier
                        .width(listW)
                        .fillMaxHeight()
                        .graphicsLayer {
                            translationX = -(1f - listP) * listW.toPx()
                            shadowElevation = if (wide) 0f else 18.dp.toPx() * listP
                        }
                        .background(c.list),
                ) {
                    NoteListPane(vm, idx, wide)
                }
            }
        }

        if (bookP > 0.001f) {
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { alpha = bookP }
                    .background(Color.Black.copy(alpha = 0.18f))
                    .clickable(remember { MutableInteractionSource() }, indication = null) { vm.notebooksOpen = false }
            )
            Box(
                Modifier
                    .width(panelW)
                    .fillMaxHeight()
                    .align(Alignment.CenterStart)
                    .graphicsLayer {
                        translationX = -(1f - bookP) * panelW.toPx() * 0.6f
                        alpha = bookP.coerceIn(0f, 1f)
                    },
            ) {
                NotebookPanel(vm, idx, bookP)
            }
        }

        if (vm.settingsOpen) SettingsSheet(vm)
    }
}

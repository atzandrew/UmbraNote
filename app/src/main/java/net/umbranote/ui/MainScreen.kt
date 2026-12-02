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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.umbranote.MainViewModel

/** Space between floating panes and around the screen edge. */
val Gap = 8.dp
val PaneShape = RectangleShape
/** Things you pick (notes, notebooks, theme and font choices) keep soft corners; surfaces are square. */
val OptionShape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
/** The notebooks window runs the full height of the left edge, so only its right side is rounded. */
val SideShape = RectangleShape

/** Shared spring for panels: quick, settles with a hint of overshoot. */
fun <T> panelSpring() = spring<T>(dampingRatio = 0.86f, stiffness = 420f)

@Composable
fun MainScreen(vm: MainViewModel) {
    val c = LocalUmbra.current
    val idx by vm.index.collectAsStateWithLifecycle()
    LaunchedEffect(idx) { vm.ensureNotebook(idx) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        Backdrop()
        val wide = maxWidth >= 600.dp
        val panelW: Dp = min(300.dp, maxWidth * 0.78f)

        // The springs overshoot a little past 0 and 1. Sizes, paddings and corner radii must not go
        // negative (Compose throws), so only clamped values are used.
        val listRaw by animateFloatAsState(if (vm.listVisible) 1f else 0f, panelSpring(), label = "list")
        val bookRaw by animateFloatAsState(if (vm.notebooksOpen) 1f else 0f, panelSpring(), label = "books")
        val listP = listRaw.coerceIn(0f, 1f)
        val bookP = bookRaw.coerceIn(0f, 1f)

        BackHandler(vm.notebooksOpen) { vm.notebooksOpen = false }
        BackHandler(!vm.notebooksOpen && !vm.listVisible) { vm.showList() }

        // The notebooks window, flush with the whole left edge of the screen. It slides in from the
        // left while the windows to its right slide over by the same distance, so its right edge
        // stays against them: one strip moving in and out together, both ways.
        if (bookP > 0.001f) {
            Box(
                Modifier
                    .width(panelW)
                    .fillMaxHeight()
                    .graphicsLayer { translationX = -(1f - bookP) * panelW.toPx() }
                    // Solid, not glass: plain dark or white by theme.
                    .clip(SideShape)
                    .background(if (c.dark) (if (c.backdrop == Color.Black) Color.Black else Color(0xFF0F1116)) else Color.White),
            ) {
                NotebookPanel(vm, idx, bookP)
            }
        }

        BoxWithConstraints(
            Modifier.fillMaxSize()
                .graphicsLayer { translationX = panelW.toPx() * bookP }
                // Panes float inside the system bars; the backdrop runs behind them edge to edge.
                // The keyboard shrinks the panes too, so the editor pane ends above it.
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime))
                .padding(Gap),
        ) {
            val listW: Dp = if (wide) min(340.dp, maxWidth * 0.4f) else maxWidth * 0.82f

            // One shape in two layers: a frosted shell at the back holds the note list; the editor is
            // a mostly opaque sheet on top. Showing the list slides the sheet aside, so the list is
            // uncovered from underneath it rather than sliding in over it.
            val reveal = listW * listP
            Box(Modifier.fillMaxSize().glass(PaneShape)) {
                if (listP > 0.001f) {
                    Box(
                        Modifier
                            .width(listW)
                            .fillMaxHeight()
                            // Drifts out from under the sheet a little behind it (parallax).
                            .graphicsLayer {
                                alpha = listP
                                translationX = (1f - listP) * 56.dp.toPx()
                            },
                    ) {
                        NoteListPane(vm, idx, wide)
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    // Wide: the sheet gives up room and reflows. Narrow: it slides, partly off screen.
                    .then(if (wide) Modifier.padding(start = reveal) else Modifier.graphicsLayer { translationX = reveal.toPx() })
                    .glass(PaneShape, elevation = 26.dp, fill = c.paper, highlight = 1f),
            ) {
                EditorPane(vm, idx, wide)
                if (!wide && listP > 0.01f) {
                    Box(
                        Modifier.fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.22f * listP))
                            .clickable(remember { MutableInteractionSource() }, indication = null) {
                                if (vm.openNoteId != null) vm.listVisible = false
                            }
                    )
                }
            }
            // While the notebooks are open, a tap on the windows pushed aside closes them.
            if (bookP > 0.001f) {
                Box(
                    Modifier.fillMaxSize()
                        .clickable(remember { MutableInteractionSource() }, indication = null) { vm.notebooksOpen = false }
                )
            }
        }

        if (vm.settingsOpen) SettingsSheet(vm)
    }
}

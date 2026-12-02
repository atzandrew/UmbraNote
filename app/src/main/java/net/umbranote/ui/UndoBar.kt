package net.umbranote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.umbranote.MainViewModel

/**
 * "Note deleted · Undo", floating at the bottom in glass after a delete. Each further delete adds
 * to the count and restarts the timer; Undo puts back every note it counts. It leaves after
 * [MainViewModel.UNDO_WINDOW_MS], and only then does sync pass the deletes on to Drive.
 */
@Composable
fun UndoBar(vm: MainViewModel) {
    val c = LocalUmbra.current
    val count = vm.undoable.size
    // Keeps the last count on screen while the bar slides away.
    var shown by remember { mutableStateOf(1) }
    if (count > 0) shown = count
    LaunchedEffect(count) {
        if (count == 0) return@LaunchedEffect
        delay(MainViewModel.UNDO_WINDOW_MS)
        vm.forgetDeletes()
    }
    Box(
        Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime))
            .padding(bottom = 20.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = count > 0,
            enter = slideInVertically(spring(dampingRatio = 0.85f, stiffness = 500f)) { it * 2 } + fadeIn(),
            exit = slideOutVertically(spring<IntOffset>(stiffness = 500f)) { it * 2 } + fadeOut(),
        ) {
            Row(
                Modifier.glass(OptionShape, elevation = 18.dp, strong = true)
                    .padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (shown == 1) "Note deleted" else "$shown notes deleted",
                    color = c.text, fontSize = 15.sp,
                )
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { vm.undoDeletes() }) {
                    Text("Undo", color = c.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

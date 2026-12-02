package net.umbranote.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * Which note row is swiped open onto its Delete button, shared between the list and the screen
 * around it, so that a touch anywhere except that button closes the row ([closeOnTouchOutside]).
 */
class SwipeOpen {
    /** Id of the open row's note, or null. */
    var row by mutableStateOf<String?>(null)

    /** Where the open row's Delete button is (set by the row while it's open). */
    var deleteButton: LayoutCoordinates? = null
    private var root: LayoutCoordinates? = null

    private fun isOnDelete(pos: Offset): Boolean {
        val d = deleteButton?.takeIf { it.isAttached } ?: return false
        val r = root?.takeIf { it.isAttached } ?: return false
        val p = d.localPositionOf(r, pos)
        return p.x >= 0f && p.y >= 0f && p.x <= d.size.width && p.y <= d.size.height
    }

    /**
     * For the screen's outermost box. While a row is open, a touch anywhere but its Delete button
     * closes it and goes no further (so it doesn't also open a note or press a button). Drags still
     * get through, so scrolling or swiping another row works straight away.
     */
    fun Modifier.closeOnTouchOutside(): Modifier = this
        .onGloballyPositioned { root = it }
        .pointerInput(this@SwipeOpen) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (row != null && !isOnDelete(down.position)) {
                    down.consume()
                    row = null
                }
            }
        }
}

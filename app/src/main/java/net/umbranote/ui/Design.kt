package net.umbranote.ui

import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp

// Shared spacing, shapes and motion, so every screen moves and lines up the same way.

/** Space between floating panes and around the screen edge. */
val Gap = 8.dp
val PaneShape = RectangleShape
/** Things you pick (notes, notebooks, theme and font choices) keep soft corners; surfaces are square. */
val OptionShape = RoundedCornerShape(8.dp)
/** The notebooks window runs the full height of the left edge, so only its right side is rounded. */
val SideShape = RectangleShape

/** Shared spring for panels: quick, settles with a hint of overshoot. */
fun <T> panelSpring() = spring<T>(dampingRatio = 0.86f, stiffness = 420f)

/**
 * The note list showing and hiding. Critically damped: it glides in and settles without any bounce,
 * slow enough to follow (about 0.45 s), and a tap mid-way reverses it from its current speed.
 */
fun <T> sheetSpring() = spring<T>(dampingRatio = 1f, stiffness = 210f)

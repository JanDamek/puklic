package dev.puklic.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.puklic.ui.resources.Res
import dev.puklic.ui.resources.a11y_mentions
import dev.puklic.ui.resources.a11y_unread
import org.jetbrains.compose.resources.stringResource

/** Marks a node as a section heading for screen reader heading navigation. */
internal fun Modifier.headingSemantics(): Modifier = semantics { heading() }

/** Makes screen readers announce content changes of this node. */
internal fun Modifier.liveRegionSemantics(mode: LiveRegionMode = LiveRegionMode.Polite): Modifier =
    semantics { liveRegion = mode }

/** Invokes [onDismiss] when Escape is pressed anywhere inside the focused subtree. */
internal fun Modifier.dismissOnEscape(onDismiss: () -> Unit): Modifier = onKeyEvent { event ->
    val isEscape = event.type == KeyEventType.KeyDown && event.key == Key.Escape
    if (isEscape) onDismiss()
    isEscape
}

private val FocusRingWidth = 2.dp
private val FocusRingShape = RoundedCornerShape(6.dp)

/**
 * Draws a 2 dp `primary` ring around the element while it holds keyboard focus; mouse and touch focus stay unchanged.
 * Place it directly before the `clickable` / `selectable` / `toggleable` (or on the modifier passed to a Material
 * button) so it observes that node's focus.
 */
@Composable
internal fun Modifier.keyboardFocusRing(shape: Shape = FocusRingShape): Modifier {
    var focused by remember { mutableStateOf(false) }
    val keyboardDriven = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val ring = if (focused && keyboardDriven) Modifier.border(FocusRingWidth, MaterialTheme.colorScheme.primary, shape) else Modifier
    return onFocusChanged { focused = it.isFocused }.then(ring)
}

/** Pointer-only scrim tap handler: dismisses on tap without becoming a focusable, announced control. */
internal fun Modifier.dismissOnScrimTap(onDismiss: () -> Unit): Modifier =
    pointerInput(onDismiss) { detectTapGestures { onDismiss() } }

/** Consumes taps so they do not reach a scrim behind this node, without adding focus or semantics. */
internal fun Modifier.consumeTaps(): Modifier = pointerInput(Unit) { detectTapGestures { } }

/** Spoken unread summary shared by rail and list rows; null when there is nothing unread. */
@Composable
internal fun unreadStateDescription(hasUnread: Boolean, mentionCount: Int): String? = when {
    mentionCount > 0 -> stringResource(Res.string.a11y_mentions, mentionCount.toString())
    hasUnread -> stringResource(Res.string.a11y_unread)
    else -> null
}

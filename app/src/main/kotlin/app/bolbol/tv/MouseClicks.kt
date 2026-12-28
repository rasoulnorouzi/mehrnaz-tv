package app.bolbol.tv

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.launch

/**
 * Air-mouse remotes of cheap TV boxes: tv-material's buttons and cards only react to the OK key, never to a click.
 * Put once at the root of the window, this focuses and presses whatever is under the pointer. Anything that handles
 * its own clicks (text fields) consumes them first and is left alone.
 */
internal fun Modifier.mouseClicks(): Modifier = composed {
    val root = LocalView.current as? RootForTest ?: return@composed this
    val scope = rememberCoroutineScope()
    pointerInput(root) {
        awaitEachGesture {
            awaitFirstDown()
            val up = waitForUpOrCancellation() ?: return@awaitEachGesture
            val node = clickableAt(root.semanticsOwner.rootSemanticsNode, up.position) ?: return@awaitEachGesture
            up.consume()
            scope.launch { focusThenClick(node) }
        }
    }
}

/** Like the remote: the focus settles first (screens react to it, e.g. the settings menu opens a page), then OK. */
private suspend fun focusThenClick(node: SemanticsNode) {
    // Twice: a list that restores its last focused item catches the first request.
    repeat(2) {
        node.config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke()
        repeat(SETTLE_FRAMES) { withFrameNanos { } }
    }
    node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
}

private const val SETTLE_FRAMES = 2

/** The topmost, innermost enabled node with a click action at [position] (window coordinates). */
private fun clickableAt(node: SemanticsNode, position: Offset): SemanticsNode? {
    for (child in node.children.asReversed()) {
        clickableAt(child, position)?.let { return it }
    }
    val clickable = SemanticsActions.OnClick in node.config && SemanticsProperties.Disabled !in node.config
    return node.takeIf { clickable && it.boundsInWindow.contains(position) }
}

package com.kudari.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Lets the user fling or drag [content] to the right to dismiss it. Dragging left does nothing.
 * Past [thresholdFraction] of its width (or on a quick fling) it slides off and [onDismissed]
 * runs; otherwise it springs back. [resetKey] restarts the state when a new item is shown.
 */
@Composable
fun SwipeRightToDismiss(
    resetKey: Any?,
    onDismissed: () -> Unit,
    modifier: Modifier = Modifier,
    thresholdFraction: Float = 0.35f,
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val offsetX = remember(resetKey) { Animatable(0f) }
    var widthPx by remember { mutableIntStateOf(0) }
    val latestOnDismissed by rememberUpdatedState(onDismissed)

    Box(
        modifier = modifier
            .onSizeChanged { widthPx = it.width }
            // TalkBack users can't swipe, so the same dismiss is offered as an action.
            .semantics {
                customActions = listOf(CustomAccessibilityAction("Dismiss") { latestOnDismissed(); true })
            }
            .offset { IntOffset(offsetX.value.roundToInt(), 0) }
            .graphicsLayer {
                val progress = if (widthPx > 0) (offsetX.value / widthPx).coerceIn(0f, 1f) else 0f
                alpha = 1f - progress * 0.8f
            }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta ->
                    scope.launch { offsetX.snapTo((offsetX.value + delta).coerceAtLeast(0f)) }
                },
                onDragStopped = { velocity ->
                    val width = widthPx.toFloat().coerceAtLeast(1f)
                    val dismiss = offsetX.value > width * thresholdFraction || velocity > 1800f
                    if (dismiss) {
                        offsetX.animateTo(width * 1.2f, tween(180))
                        latestOnDismissed()
                    } else {
                        offsetX.animateTo(0f, tween(200))
                    }
                }
            )
    ) {
        content()
    }
}

package app.storyarc.feature.library

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos

/**
 * The scroll state of an add sheet, which scrolls to the end when [step] changes.
 *
 * The result of Connect (the signed-in line, the Add button, a failure sentence) is the last
 * thing in the form, and on a phone it was drawn below the visible part of the sheet. The form
 * opens at its top: the first value of [step] scrolls nothing.
 */
@Composable
internal fun rememberScrollToEnd(step: Any?): ScrollState {
    val state = rememberScrollState()
    var seen by remember { mutableStateOf(step) }
    LaunchedEffect(step) {
        if (seen == step) return@LaunchedEffect
        seen = step
        withFrameNanos { } // the new content is measured by the next frame
        state.animateScrollTo(state.maxValue)
    }
    return state
}

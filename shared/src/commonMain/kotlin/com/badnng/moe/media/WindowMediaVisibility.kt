package com.badnng.moe.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf

/** The native activity flow also reaches media owners while the scene frame clock is parked. */
val LocalWindowActivity = staticCompositionLocalOf<StateFlow<Boolean>?> { null }

/** A window shares its lifecycle-aware UI subscription with the consumers in its scene. */
val LocalWindowActivityState = staticCompositionLocalOf<State<Boolean>?> { null }

@Composable
internal fun windowActivityAllowsAnimation(): Boolean =
    LocalWindowActivityState.current?.value
        ?: (LocalWindowActivity.current?.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)?.value != false)

/** Loss of either owner cancels the timer or outstanding frame wait. Recovery waits for events. */
internal suspend fun whileMediaVisible(
    activity: StateFlow<Boolean>?,
    visible: () -> Boolean,
    run: suspend () -> Unit,
) {
    combine(activity ?: flowOf(true), snapshotFlow(visible)) { windowActive, contentVisible ->
        windowActive && contentVisible
    }.distinctUntilChanged().collectLatest { if (it) run() }
}

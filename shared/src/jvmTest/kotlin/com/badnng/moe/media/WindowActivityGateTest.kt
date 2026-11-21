package com.badnng.moe.media

import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class WindowActivityGateTest {
    @Test
    fun transparentOrInactiveOwnersCancelTimersUntilBothAreVisible() = runTest {
        val activity = MutableStateFlow(true)
        val alpha = mutableFloatStateOf(0f)
        var ticks = 0
        backgroundScope.launch {
            whileMediaVisible(activity, { alpha.floatValue > 0f }) {
                while (true) {
                    ticks++
                    delay(16L)
                }
            }
        }
        runCurrent()
        advanceTimeBy(100)
        assertEquals(0, ticks)

        Snapshot.withMutableSnapshot { alpha.floatValue = .2f }
        runCurrent()
        advanceTimeBy(50)
        assertEquals(4, ticks)

        activity.value = false
        runCurrent()
        advanceTimeBy(100)
        assertEquals(4, ticks)

        Snapshot.withMutableSnapshot { alpha.floatValue = 0f }
        activity.value = true
        runCurrent()
        advanceTimeBy(100)
        assertEquals(4, ticks)

        Snapshot.withMutableSnapshot { alpha.floatValue = 1f }
        runCurrent()
        advanceTimeBy(50)
        assertEquals(8, ticks)

        Snapshot.withMutableSnapshot { alpha.floatValue = 0f }
        runCurrent()
        advanceTimeBy(100)
        assertEquals(8, ticks)
    }

    @Test
    fun minimizationPausesWithoutSceneFramesAndFocusDoesNotResume() = runTest {
        val focused = MutableStateFlow(true)
        val minimized = MutableStateFlow(false)
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gate = WindowActivityGate(focused, minimized, dispatcher)
        var playing = true
        var pauses = 0
        val observer = observeWindowInactivity(gate.active, { playing = false; pauses++ }, dispatcher)
        try {
            runCurrent()
            assertTrue(gate.active.value)
            minimized.value = true
            runCurrent()
            assertFalse(gate.active.value)
            assertFalse(playing)
            assertEquals(1, pauses)
            minimized.value = false
            runCurrent()
            assertTrue(gate.active.value)
            assertFalse(playing)
            assertEquals(1, pauses)
            focused.value = false
            runCurrent()
            assertEquals(2, pauses)
        } finally { observer.close(); gate.close() }
    }

    @Test
    fun inactiveRegistrationPausesImmediatelyAndDisposalStopsObservation() = runTest {
        val activity = MutableStateFlow(false)
        var pauses = 0
        val observer = observeWindowInactivity(activity, { pauses++ }, StandardTestDispatcher(testScheduler))
        assertEquals(1, pauses)
        observer.close()
        activity.value = true
        runCurrent()
        activity.value = false
        runCurrent()
        assertEquals(1, pauses)
    }
}

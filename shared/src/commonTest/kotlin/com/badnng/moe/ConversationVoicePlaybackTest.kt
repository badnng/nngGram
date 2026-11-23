package com.badnng.moe

import com.badnng.moe.media.VoiceNotePlaybackState
import com.badnng.moe.media.VoiceNotePlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConversationVoicePlaybackTest {
    @Test
    fun switchingNotesClosesThePreviousOwnerAndPauseRequiresAnExplicitResume() {
        val playback = ConversationVoicePlayback()
        val first = FakePlayer()
        val second = FakePlayer()
        val firstTarget = VoicePlaybackTarget(1, 5)
        val secondTarget = VoicePlaybackTarget(2, 5)
        assertNull(playback.binding)

        playback.toggle(firstTarget) { first }
        assertEquals(listOf("play"), first.events)
        val previousOwner = checkNotNull(playback.binding)
        playback.pause()
        playback.pause()
        assertEquals(listOf("play", "pause"), first.events)
        assertFalse(playback.requested)
        playback.toggle(firstTarget) { error("Pause must retain the same player") }
        assertEquals(listOf("play", "pause", "play"), first.events)

        playback.toggle(secondTarget) { second }
        assertEquals(listOf("play", "pause", "play", "close"), first.events)
        playback.finished(previousOwner)
        assertTrue(playback.requested)
        playback.clear()
        assertEquals(listOf("play", "close"), second.events)
        assertNull(playback.binding)
    }

    private class FakePlayer : VoiceNotePlayer {
        override val state = MutableStateFlow(VoiceNotePlaybackState())
        val events = mutableListOf<String>()
        override fun play() { events += "play" }
        override fun pause() { events += "pause" }
        override fun close() { events += "close" }
    }
}

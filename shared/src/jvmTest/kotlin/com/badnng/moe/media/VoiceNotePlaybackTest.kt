package com.badnng.moe.media

import com.badnng.moe.chat.ChatResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class VoiceNotePlaybackTest {
    @Test
    fun inactiveCreationAndStaleFirstPcmNeverOpenTheDevice() {
        val active = AtomicBoolean(false)
        val opened = AtomicInteger()
        val decoderStarts = AtomicInteger()
        val input = ControlledPcm(0, 1_920)
        val decoder = FakeProcess(input)
        val player = JvmVoiceNotePlayer(256, 2, reader(), active::get,
            audioFactory = { opened.incrementAndGet(); RecordingOutput() },
            openDecoder = { _, _, _ -> decoderStarts.incrementAndGet(); decoder })
        player.use {
            player.play()
            assertFalse(player.state.value.loading)
            assertEquals(0, decoderStarts.get())

            active.set(true)
            player.play()
            assertTrue(input.readPending.await(4, TimeUnit.SECONDS))
            assertEquals(1, decoderStarts.get())
            assertEquals(0, opened.get())

            active.set(false)
            input.allowNextRead.countDown()
            assertFalse(player.awaitState { !it.loading }.started)
            assertEquals(0, opened.get())
            assertTrue(decoder.destroyed.get())
        }
    }

    @Test
    fun explicitPauseClosesCurrentRangeAndResumesThroughASeparateRun() {
        val firstPcm = ControlledPcm(1_920, 0)
        val firstDecoder = FakeProcess(firstPcm)
        val lastDecoder = FakeProcess(ByteArrayInputStream(ByteArray(1_920)))
        val firstOutput = RecordingOutput()
        val lastOutput = RecordingOutput()
        val outputs = AtomicInteger()
        val urls = mutableListOf<String>()
        val offsets = mutableListOf<Double>()
        val released = AtomicInteger()
        val player = JvmVoiceNotePlayer(256, 2, reader(released), { true },
            audioFactory = { if (outputs.getAndIncrement() == 0) firstOutput else lastOutput },
            openDecoder = { url, offset, _ ->
                urls.add(url)
                offsets.add(offset)
                if (urls.size == 1) firstDecoder else lastDecoder
            })
        player.use {
            player.play()
            assertTrue(firstPcm.readPending.await(4, TimeUnit.SECONDS))
            val running = player.awaitState { it.started }
            assertTrue(running.playing)
            assertEquals(0.01, running.positionSeconds)
            assertEquals(1_920, firstOutput.written)
            player.pause()
            assertFalse(player.state.value.playing)
            assertEquals(running.positionSeconds, player.state.value.positionSeconds)
            assertTrue(firstDecoder.destroyed.get())
            assertTrue(firstOutput.closed)
            assertEquals(1, released.get())

            player.play()
            val finished = player.awaitState { it.ended }
            assertTrue(finished.started)
            assertFalse(finished.playing)
            assertFalse(finished.failed)
            assertEquals(listOf(0.0, running.positionSeconds), offsets)
            assertNotEquals(urls[0], urls[1])
            assertTrue(lastOutput.drained)
            assertTrue(lastOutput.closed)
            assertTrue(lastDecoder.destroyed.get())
            assertEquals(2, released.get())
        }
    }

    @Test
    fun malformedFirstPcmFailsWithoutOpeningOutput() {
        val decoder = FakeProcess(ByteArrayInputStream(ByteArray(3)))
        val opened = AtomicInteger()
        val player = JvmVoiceNotePlayer(256, 2, reader(), { true },
            audioFactory = { opened.incrementAndGet(); RecordingOutput() },
            openDecoder = { _, _, _ -> decoder })
        player.use {
            player.play()
            val failed = player.awaitState { it.failed }
            assertFalse(failed.playing)
            assertFalse(failed.started)
            assertEquals(0, opened.get())
            assertTrue(decoder.destroyed.get())
        }
    }

    private fun reader(released: AtomicInteger = AtomicInteger()) = MediaRangeReader(
        read = { _, _, result -> result(ChatResult(ByteArray(0))) },
        release = { released.incrementAndGet() },
    )

    private fun VoiceNotePlayer.awaitState(accept: (VoiceNotePlaybackState) -> Boolean) = runBlocking {
        withTimeout(4_000) { state.first { accept(it) } }
    }

    private class RecordingOutput : VideoAudioOutput {
        var written = 0
        var drained = false
        var closed = false
        override fun start() = Unit
        override fun write(bytes: ByteArray, length: Int) { written += length }
        override fun drain() { drained = true }
        override fun close() { closed = true }
    }

    private class FakeProcess(private val pcm: InputStream) : Process() {
        val destroyed = AtomicBoolean()
        override fun getOutputStream(): OutputStream = OutputStream.nullOutputStream()
        override fun getInputStream(): InputStream = pcm
        override fun getErrorStream(): InputStream = InputStream.nullInputStream()
        override fun waitFor() = 0
        override fun waitFor(timeout: Long, unit: TimeUnit) = true
        override fun exitValue() = 0
        override fun destroy() {
            destroyed.set(true)
            pcm.close()
        }
    }

    private class ControlledPcm(initialBytes: Int, afterReleaseBytes: Int) : InputStream() {
        private val initial = ByteArrayInputStream(ByteArray(initialBytes))
        private val afterRelease = ByteArrayInputStream(ByteArray(afterReleaseBytes))
        val readPending = CountDownLatch(1)
        val allowNextRead = CountDownLatch(1)

        override fun read(): Int = error("Expected a bounded PCM block")

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            val beforePause = initial.read(bytes, offset, length)
            if (beforePause >= 0) return beforePause
            readPending.countDown()
            check(allowNextRead.await(5, TimeUnit.SECONDS))
            return afterRelease.read(bytes, offset, length)
        }

        override fun close() { allowNextRead.countDown() }
    }
}

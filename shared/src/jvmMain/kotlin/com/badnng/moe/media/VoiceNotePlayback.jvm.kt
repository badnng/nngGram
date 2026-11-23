package com.badnng.moe.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

internal actual fun createVoiceNotePlayer(
    streamSize: Long,
    durationSeconds: Int,
    reader: MediaRangeReader,
    sourceIsActive: () -> Boolean,
): VoiceNotePlayer = JvmVoiceNotePlayer(streamSize, durationSeconds, reader, sourceIsActive)

internal class JvmVoiceNotePlayer(
    private val streamSize: Long,
    private val durationSeconds: Int,
    private val reader: MediaRangeReader,
    private val sourceIsActive: () -> Boolean,
    private val audioFactory: () -> VideoAudioOutput = DesktopAudio::output,
    private val openDecoder: (String, Double, Double) -> Process = ::openVoiceNoteDecoder,
) : VoiceNotePlayer {
    init {
        require(streamSize in 1..MAX_VOICE_PLAYBACK_BYTES)
        require(durationSeconds in 1..MAX_VOICE_PLAYBACK_SECONDS)
    }

    private val guard = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow(VoiceNotePlaybackState(loading = false))
    override val state = mutableState.asStateFlow()
    private var run: PlaybackRun? = null
    private var closed = false

    override fun play() = synchronized(guard) {
        if (closed || run != null || !sourceIsActive()) return@synchronized
        val previous = mutableState.value
        val offset = if (previous.ended) 0.0 else previous.positionSeconds
        val current = PlaybackRun(offset)
        run = current
        mutableState.value = previous.copy(loading = true, failed = false, ended = false, positionSeconds = offset)
        current.decodeJob = scope.launch { decode(current) }
        current.watchdog = scope.launch {
            while (isActive) {
                delay(250)
                val active = sourceIsActive()
                if (!active || System.nanoTime() - current.lastProgressNanos > STALL_NANOS) {
                    retire(current, failed = active)
                    break
                }
            }
        }
    }

    override fun pause() {
        synchronized(guard) { run?.let { retire(it) } }
    }

    override fun close() = synchronized(guard) {
        if (closed) return@synchronized
        closed = true
        run?.let { retire(it) }
        scope.cancel()
    }

    private fun decode(current: PlaybackRun) {
        try {
            requireOwner(current)
            // Each run owns its loopback route. Resuming creates fresh native range leases.
            val source = own(current, ProgressiveVideoSource(streamSize, reader), ProgressiveVideoSource::close)
            requireOwner(current)
            // Native duration is expressed in whole seconds. Allow the fractional tail.
            val remaining = durationSeconds + 1.0 - current.offset
            val pcmBudget = (remaining * SAMPLE_RATE).toLong() * FRAME_BYTES
            val decoder = own(current, openDecoder(source.url, current.offset, remaining)) { it.destroyForcibly() }
            val buffer = ByteArray(PCM_BLOCK_BYTES)
            decoder.inputStream.use { pcm ->
                var written = 0L
                var count = pcm.readNBytes(buffer, 0, minOf(buffer.size.toLong(), pcmBudget).toInt())
                check(count > 0 && count % FRAME_BYTES == 0)
                val output = synchronized(guard) {
                    if (!owns(current)) throw CancellationException()
                    own(current, audioFactory(), VideoAudioOutput::close).also { it.start() }
                }
                while (count > 0) {
                    requireOwner(current)
                    check(count % FRAME_BYTES == 0)
                    output.write(buffer, count)
                    written += count
                    current.lastProgressNanos = System.nanoTime()
                    synchronized(guard) {
                        if (!owns(current)) throw CancellationException()
                        val position = current.offset + written.toDouble() / PCM_BYTES_PER_SECOND
                        mutableState.value = mutableState.value.copy(loading = false, playing = true, started = true,
                            positionSeconds = position.coerceAtMost(durationSeconds.toDouble()))
                    }
                    val limit = minOf(buffer.size.toLong(), pcmBudget - written).toInt()
                    count = if (limit > 0) pcm.readNBytes(buffer, 0, limit) else 0
                }
                requireOwner(current)
                check(decoder.waitFor(2, TimeUnit.SECONDS) && decoder.exitValue() == 0)
                output.drain()
                requireOwner(current)
                retire(current, ended = true)
            }
        } catch (_: CancellationException) {
            retire(current)
        } catch (_: Exception) {
            retire(current, failed = sourceIsActive())
        }
    }

    private fun owns(current: PlaybackRun) = !closed && run === current && sourceIsActive()

    private fun requireOwner(current: PlaybackRun) {
        if (!synchronized(guard) { owns(current) }) throw CancellationException()
    }

    private fun <T> own(current: PlaybackRun, resource: T, release: (T) -> Unit): T {
        synchronized(guard) {
            if (owns(current)) {
                current.cleanup.add { release(resource) }
                return resource
            }
        }
        runCatching { release(resource) }
        throw CancellationException()
    }

    private fun retire(current: PlaybackRun, failed: Boolean = false, ended: Boolean = false) = synchronized(guard) {
        if (run !== current) return@synchronized
        run = null
        current.decodeJob?.cancel()
        current.watchdog?.cancel()
        current.cleanup.asReversed().forEach { cleanup -> runCatching { cleanup() } }
        current.cleanup.clear()
        mutableState.value = mutableState.value.copy(loading = false, playing = false, failed = failed, ended = ended,
            positionSeconds = if (ended) durationSeconds.toDouble() else mutableState.value.positionSeconds)
    }

    private class PlaybackRun(val offset: Double) {
        val cleanup = mutableListOf<() -> Unit>()
        var decodeJob: Job? = null
        var watchdog: Job? = null
        @Volatile var lastProgressNanos = System.nanoTime()
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
        const val FRAME_BYTES = 4
        const val PCM_BYTES_PER_SECOND = SAMPLE_RATE * FRAME_BYTES
        const val PCM_BLOCK_BYTES = PCM_BYTES_PER_SECOND / 100
        const val STALL_NANOS = 15_000_000_000L
    }
}

private fun openVoiceNoteDecoder(url: String, offset: Double, remaining: Double): Process {
    val ffmpeg = checkNotNull(MediaDecoder.findFfmpeg())
    // TDLib stores voice notes as Ogg/Opus, MP3 or M4A. Probe the native bytes within those formats.
    val command = listOf(ffmpeg.toString(), "-nostdin", "-hide_banner", "-loglevel", "error", "-xerror",
        "-protocol_whitelist", "http,tcp,pipe", "-max_alloc", "16777216", "-format_whitelist", "ogg,mp3,mov",
        "-codec_whitelist", "opus,mp3,mp3float,aac,aac_fixed,alac") + AttachmentFiles.streamingInputOptions +
        listOf("-ss", offset.toString(), "-vn", "-sn", "-dn", "-threads", "1", "-i", url,
            "-map", "0:a:0", "-t", remaining.toString(),
            "-ac", "2", "-ar", "48000", "-c:a", "pcm_s16le", "-f", "s16le", "pipe:1")
    return ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
}

package com.darkmatter.music

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Reproductor FluidSynth para MIDI multipista combinado y SoundFont SF2.
 * Mantiene los nombres de métodos JNI utilizados por MainActivity.
 */
class FluidSynthEngine(private val sampleRate: Int = 44100) : Closeable {
    private var audioTrack: AudioTrack? = null
    private val rendering = AtomicBoolean(false)
    private val initialized = AtomicBoolean(false)
    private var renderThread: Thread? = null

    external fun nativeInit(sf2Path: String, sampleRate: Int): Boolean
    external fun nativeLoadMidi(midiPath: String): Boolean
    external fun nativePlay(): Boolean
    external fun nativeStop()
    external fun nativeSeek(tick: Int)
    external fun nativeSetChannelMix(channel: Int, volume: Float, muted: Boolean)
    external fun nativeRender(output: ShortArray, frames: Int): Int
    external fun nativeRelease()

    init {
        System.loadLibrary("darkmatter_fluidsynth")
    }

    @Synchronized
    fun initialize(soundFontFile: String): Boolean {
        releaseAudioOnly()
        if (initialized.getAndSet(false)) runCatching { nativeRelease() }

        val ok = runCatching { nativeInit(soundFontFile, sampleRate) }.getOrDefault(false)
        if (!ok) return false
        initialized.set(true)

        val minBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBytes <= 0) {
            initialized.set(false)
            runCatching { nativeRelease() }
            return false
        }

        return try {
            audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBytes * 2, sampleRate))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .also {
                    if (it.state != AudioTrack.STATE_INITIALIZED) {
                        it.release()
                        error("Android no pudo inicializar la salida de audio.")
                    }
                }
            true
        } catch (_: Throwable) {
            audioTrack?.release()
            audioTrack = null
            initialized.set(false)
            runCatching { nativeRelease() }
            false
        }
    }

    @Synchronized
    fun loadMidi(midiFile: String): Boolean {
        if (!initialized.get() || midiFile.isBlank()) return false
        stop()
        return runCatching { nativeLoadMidi(midiFile) }.getOrDefault(false)
    }

    @Synchronized
    fun play(): Boolean {
        if (!initialized.get()) return false
        val track = audioTrack ?: return false
        if (!runCatching { nativePlay() }.getOrDefault(false)) return false

        return try {
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
            if (rendering.compareAndSet(false, true)) {
                renderThread = thread(
                    name = "DarkMatter-FluidSynth",
                    isDaemon = true
                ) {
                    val frames = 1024
                    val pcm = ShortArray(frames * 2)
                    while (rendering.get()) {
                        val rendered = try {
                            nativeRender(pcm, frames)
                        } catch (_: Throwable) {
                            -1
                        }
                        if (rendered <= 0) {
                            try {
                                Thread.sleep(8)
                            } catch (_: InterruptedException) {
                                break
                            }
                            continue
                        }

                        var offset = 0
                        val count = (rendered.coerceAtMost(frames)) * 2
                        while (offset < count && rendering.get()) {
                            val written = track.write(pcm, offset, count - offset)
                            if (written <= 0) break
                            offset += written
                        }
                    }
                }
            }
            true
        } catch (_: Throwable) {
            rendering.set(false)
            runCatching { nativeStop() }
            false
        }
    }

    @Synchronized
    fun stop() {
        rendering.set(false)
        renderThread?.let { worker ->
            if (worker !== Thread.currentThread()) {
                runCatching { worker.join(1200) }
            }
        }
        renderThread = null
        if (initialized.get()) runCatching { nativeStop() }

        audioTrack?.let { track ->
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
                track.flush()
                if (track.playState != AudioTrack.PLAYSTATE_STOPPED) track.stop()
            }
        }
    }

    fun seek(tick: Int) {
        if (initialized.get()) runCatching { nativeSeek(tick.coerceAtLeast(0)) }
    }

    fun setChannelMix(channel: Int, volume: Float, muted: Boolean) {
        if (initialized.get()) {
            runCatching {
                nativeSetChannelMix(channel, volume.coerceIn(0f, 1f), muted)
            }
        }
    }

    private fun releaseAudioOnly() {
        rendering.set(false)
        renderThread?.let { worker ->
            if (worker !== Thread.currentThread()) runCatching { worker.join(1200) }
        }
        renderThread = null
        audioTrack?.let { runCatching { it.release() } }
        audioTrack = null
    }

    @Synchronized
    override fun close() {
        stop()
        releaseAudioOnly()
        if (initialized.getAndSet(false)) runCatching { nativeRelease() }
    }
}

package com.darkmatter.music

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Motor FluidSynth. Carga un SoundFont SF2 y reproduce un único MIDI maestro.
 * Los canales MIDI se mezclan con setChannelMix().
 */
class FluidSynthEngine(
    private val sampleRate: Int = 44100
) : Closeable {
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
        val ok = nativeInit(soundFontFile, sampleRate)
        initialized.set(ok)
        if (!ok) return false

        val minBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBytes <= 0) {
            nativeRelease()
            initialized.set(false)
            return false
        }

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
            .setBufferSizeInBytes(maxOf(minBytes * 2, sampleRate / 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        return true
    }

    @Synchronized
    fun loadMidi(midiFile: String): Boolean {
        if (!initialized.get()) return false
        stop()
        return nativeLoadMidi(midiFile)
    }

    @Synchronized
    fun play(): Boolean {
        if (!initialized.get() || audioTrack == null || !nativePlay()) return false
        val track = audioTrack ?: return false
        if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
        if (rendering.compareAndSet(false, true)) {
            renderThread = thread(name = "DarkMatter-FluidSynth", isDaemon = true) {
                val frames = 1024
                val pcm = ShortArray(frames * 2)
                while (rendering.get()) {
                    val rendered = nativeRender(pcm, frames)
                    if (rendered <= 0) {
                        Thread.sleep(5)
                        continue
                    }
                    var offset = 0
                    val count = rendered * 2
                    while (offset < count && rendering.get()) {
                        val written = track.write(pcm, offset, count - offset)
                        if (written < 0) break
                        offset += written
                    }
                }
            }
        }
        return true
    }

    @Synchronized
    fun pause() {
        rendering.set(false)
        renderThread?.join(500)
        renderThread = null
        audioTrack?.pause()
        audioTrack?.flush()
        nativeStop()
    }

    @Synchronized
    fun stop() {
        rendering.set(false)
        renderThread?.join(500)
        renderThread = null
        runCatching { nativeStop() }
        audioTrack?.pause()
        audioTrack?.flush()
        audioTrack?.stop()
    }

    fun seek(tick: Int) {
        nativeSeek(tick.coerceAtLeast(0))
    }

    fun setChannelMix(channel: Int, volume: Float, muted: Boolean) {
        nativeSetChannelMix(channel, volume.coerceIn(0f, 1f), muted)
    }

    private fun releaseAudioOnly() {
        rendering.set(false)
        renderThread?.join(500)
        renderThread = null
        audioTrack?.release()
        audioTrack = null
    }

    @Synchronized
    override fun close() {
        stop()
        releaseAudioOnly()
        if (initialized.getAndSet(false)) nativeRelease()
    }
}

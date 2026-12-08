package com.example.parcial3

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class WhiteNoiseAudioEngine {
    private var audioTrack: AudioTrack? = null
    private var renderThread: Thread? = null

    @Volatile
    private var isRunning = false

    @Volatile
    var modulationFreqHz: Float = 10f

    @Volatile
    var volumePct: Float = 50f

    @Volatile
    var tonePitchPct: Float = 50f

    @Volatile
    var isWhiteNoiseMode: Boolean = true

    fun start() {
        if (isRunning) return
        val sampleRate = 22050
        val minBufferSize = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        val track = AudioTrack.Builder()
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
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack = track
        isRunning = true
        track.play()

        renderThread = Thread {
            val buffer = ShortArray(minBufferSize / 2)
            var modPhase = 0.0
            var carrierPhase = 0.0
            var lastFilteredSample = 0.0

            while (isRunning) {
                val vol = (volumePct / 100f).coerceIn(0f, 1f)
                val alpha = 0.04 + (tonePitchPct / 100.0) * 0.96
                val carrierFreq = 140.0 + (tonePitchPct / 100.0) * 340.0
                val modStep = (2.0 * PI * modulationFreqHz) / sampleRate
                val carrierStep = (2.0 * PI * carrierFreq) / sampleRate

                for (i in buffer.indices) {
                    val envelope = 0.675 + 0.325 * sin(modPhase)
                    modPhase += modStep
                    if (modPhase > 2.0 * PI) modPhase -= 2.0 * PI

                    val rawSource = if (isWhiteNoiseMode) {
                        val white = Random.nextDouble(-1.0, 1.0)
                        lastFilteredSample += alpha * (white - lastFilteredSample)
                        lastFilteredSample
                    } else {
                        val tone = sin(carrierPhase)
                        carrierPhase += carrierStep
                        if (carrierPhase > 2.0 * PI) carrierPhase -= 2.0 * PI
                        tone
                    }

                    val finalSample = (rawSource * envelope * vol * Short.MAX_VALUE)
                        .toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    buffer[i] = finalSample.toShort()
                }
                track.write(buffer, 0, buffer.size)
            }
        }.apply { start() }
    }

    fun stop() {
        isRunning = false
        try {
            renderThread?.join(300)
        } catch (_: InterruptedException) {
        }
        renderThread = null
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: IllegalStateException) {
        }
        audioTrack = null
    }
}
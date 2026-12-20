package app.skywing.live

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import kotlin.concurrent.thread
import kotlin.math.sqrt

/**
 * 16 kHz PCM mono mic capture with AEC/NS and echo-gate / barge-in detection
 * (RMS >= 4500 for 3 consecutive chunks interrupts AI playback).
 */
class MicRecorder(
    private val sampleRate: Int = 16000,
    private val onPcmChunk: (ByteArray) -> Unit,
    private val onBargeIn: () -> Unit
) {
    @Volatile private var running = false
    @Volatile var speakerPlaying = false
    private var bargeInStreak = 0
    private var audioRecord: AudioRecord? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val chunkBytes = (sampleRate / 10) * 2 // 100 ms of 16-bit mono PCM
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, chunkBytes * 2)
        )
        audioRecord = rec

        if (AcousticEchoCanceler.isAvailable()) {
            AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = true
        }
        if (NoiseSuppressor.isAvailable()) {
            NoiseSuppressor.create(rec.audioSessionId)?.enabled = true
        }

        running = true
        rec.startRecording()

        thread(name = "SkyWing-Mic") {
            val buf = ByteArray(chunkBytes)
            while (running) {
                val read = rec.read(buf, 0, buf.size)
                if (read <= 0) continue
                val chunk = if (read == buf.size) buf.copyOf() else buf.copyOf(read)
                if (speakerPlaying) {
                    val rms = computeRms(chunk)
                    if (rms >= 4500.0) {
                        bargeInStreak++
                        if (bargeInStreak >= 3) {
                            bargeInStreak = 0
                            onBargeIn()
                        }
                    } else {
                        bargeInStreak = 0
                    }
                    continue // echo gate: silence mic while AI speaks
                }
                bargeInStreak = 0
                onPcmChunk(chunk)
            }
        }
    }

    fun stop() {
        running = false
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Exception) {}
        audioRecord = null
    }

    private fun computeRms(pcm16: ByteArray): Double {
        var sum = 0.0
        val samples = pcm16.size / 2
        if (samples == 0) return 0.0
        var i = 0
        while (i + 1 < pcm16.size) {
            val lo = pcm16[i].toInt() and 0xFF
            val hi = pcm16[i + 1].toInt()
            val s = (hi shl 8) or lo
            sum += s * s
            i += 2
        }
        return sqrt(sum / samples)
    }
}

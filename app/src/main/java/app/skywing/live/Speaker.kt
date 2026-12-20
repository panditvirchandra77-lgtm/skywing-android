package app.skywing.live

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/**
 * 24 kHz PCM mono AudioTrack player for Gemini Live voice output.
 */
class Speaker(sampleRate: Int = 24000) {
    private val minBuf = AudioTrack.getMinBufferSize(
        sampleRate,
        AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_16BIT
    )

    private val track = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
        )
        .setBufferSizeInBytes(maxOf(minBuf, 4800))
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()

    fun start() {
        if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
            track.play()
        }
    }

    fun writePcm(pcm24k: ByteArray) {
        if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
            track.play()
        }
        track.write(pcm24k, 0, pcm24k.size)
    }

    fun interrupt() {
        try {
            track.pause()
            track.flush()
        } catch (_: Exception) {}
    }

    fun release() {
        try {
            track.stop()
            track.release()
        } catch (_: Exception) {}
    }
}

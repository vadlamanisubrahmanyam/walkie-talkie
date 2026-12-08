package com.subbu.pocketptt.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Log

/**
 * Captures 16 kHz mono voice on its own thread and hands out ADPCM blocks of
 * [BLOCK_SAMPLES] samples (250 ms). [onBlock] runs on the recorder thread;
 * `last = true` marks the final block after [stop].
 */
class Recorder(private val onBlock: (seq: Int, adpcm: ByteArray, last: Boolean) -> Unit) {

    @Volatile private var running = false
    private var thread: Thread? = null

    /** Peak level of the last block, 0..1, for the on-screen meter. */
    @Volatile var level: Float = 0f
        private set

    @SuppressLint("MissingPermission") // caller checks RECORD_AUDIO first
    fun start(): Boolean {
        if (running) return true
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return false
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, BLOCK_SAMPLES * 2 * 2),
            )
        } catch (e: Exception) {
            Log.e(TAG, "AudioRecord failed", e)
            return false
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return false
        }
        val ns = if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(record.audioSessionId)?.apply { setEnabled(true) } }.getOrNull() else null
        val agc = if (AutomaticGainControl.isAvailable()) runCatching { AutomaticGainControl.create(record.audioSessionId)?.apply { setEnabled(true) } }.getOrNull() else null

        running = true
        thread = Thread({
            val encoder = AdpcmEncoder()
            val buf = ShortArray(BLOCK_SAMPLES)
            var seq = 0
            try {
                record.startRecording()
                var filled = 0
                while (running) {
                    val n = record.read(buf, filled, BLOCK_SAMPLES - filled)
                    if (n < 0) break
                    filled += n
                    if (filled == BLOCK_SAMPLES) {
                        level = peak(buf, filled)
                        onBlock(seq++, encoder.encode(buf, filled), false)
                        filled = 0
                    }
                }
                // Flush what was captured after the last full block, flagged as the end.
                onBlock(seq, encoder.encode(buf, filled), true)
            } catch (e: Exception) {
                Log.e(TAG, "recording failed", e)
                onBlock(seq, ByteArray(0), true)
            } finally {
                level = 0f
                runCatching { record.stop() }
                ns?.release()
                agc?.release()
                record.release()
            }
        }, "ptt-recorder").apply { priority = Thread.MAX_PRIORITY; start() }
        return true
    }

    fun stop() {
        running = false
    }

    private fun peak(buf: ShortArray, n: Int): Float {
        var max = 0
        for (i in 0 until n) {
            val v = kotlin.math.abs(buf[i].toInt())
            if (v > max) max = v
        }
        return max / 32768f
    }

    companion object {
        const val SAMPLE_RATE = 16000
        const val BLOCK_SAMPLES = 4000 // 250 ms
        private const val TAG = "Recorder"
    }
}

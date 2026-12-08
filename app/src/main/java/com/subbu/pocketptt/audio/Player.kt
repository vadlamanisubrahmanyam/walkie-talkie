package com.subbu.pocketptt.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log

/**
 * Plays incoming transmissions one at a time, in arrival order, so two people
 * talking at once are heard one after the other instead of mixed into noise.
 * Each transmission gets a short jitter buffer before it starts.
 */
class Player(private val listener: Listener) {

    interface Listener {
        fun onTalkStart(msgId: String, sender: String)
        /** [pcm] is the whole transmission (capped), kept for replay. */
        fun onTalkEnd(msgId: String, sender: String, durationMs: Long, pcm: ShortArray)
    }

    private class Stream(val id: String, val sender: String) {
        val queue = ArrayDeque<ShortArray>()
        val all = ArrayList<ShortArray>()
        var ended = false
        var started = false
        val createdAt = System.currentTimeMillis()
        var lastArrival = createdAt
        var samples = 0L
    }

    private val lock = Object()
    private val streams = LinkedHashMap<String, Stream>()
    private val done = LinkedHashSet<String>() // finished ids: late blocks are dropped
    private val replayQueue = ArrayDeque<ShortArray>()
    @Volatile private var running = true
    @Volatile var paused = false // true while we are transmitting (half duplex)

    private val track: AudioTrack = run {
        val minBuf = AudioTrack.getMinBufferSize(Recorder.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(Recorder.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBuf, Recorder.SAMPLE_RATE)) // >= 0.5 s
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private val thread = Thread({ loop() }, "ptt-player").apply { priority = Thread.MAX_PRIORITY; start() }

    fun push(msgId: String, sender: String, pcm: ShortArray, last: Boolean) {
        synchronized(lock) {
            if (msgId in done) return
            val s = streams.getOrPut(msgId) { Stream(msgId, sender) }
            if (s.ended) return
            if (pcm.isNotEmpty()) {
                s.queue.addLast(pcm)
                if (s.samples < MAX_KEEP_SAMPLES) s.all.add(pcm)
                s.samples += pcm.size
            }
            if (last) s.ended = true
            s.lastArrival = System.currentTimeMillis()
            lock.notifyAll()
        }
    }

    fun replay(pcm: ShortArray) {
        synchronized(lock) {
            replayQueue.addLast(pcm)
            lock.notifyAll()
        }
    }

    fun release() {
        running = false
        synchronized(lock) { lock.notifyAll() }
    }

    private fun loop() {
        try {
            track.play()
            while (running) {
                var toWrite: ShortArray? = null
                var finished: Stream? = null
                var startedNow: Stream? = null
                synchronized(lock) {
                    val now = System.currentTimeMillis()
                    val cur: Stream? = streams.values.firstOrNull()
                    if (paused) {
                        lock.wait(100)
                    } else if (replayQueue.isNotEmpty() && (cur == null || !cur.started)) {
                        toWrite = replayQueue.removeFirst()
                    } else if (cur == null) {
                        lock.wait(500)
                    } else if (!cur.started && !cur.ended && cur.queue.size < 2 && now - cur.createdAt < JITTER_MS) {
                        lock.wait(50)
                    } else if (cur.queue.isNotEmpty()) {
                        if (!cur.started) {
                            cur.started = true
                            startedNow = cur
                        }
                        toWrite = cur.queue.removeFirst()
                    } else if (cur.ended || now - cur.lastArrival > STALL_MS) {
                        streams.remove(cur.id)
                        done.add(cur.id)
                        if (done.size > 200) done.remove(done.first())
                        finished = cur
                    } else {
                        lock.wait(50)
                    }
                }
                startedNow?.let { listener.onTalkStart(it.id, it.sender) }
                toWrite?.let { writeFully(it) }
                finished?.let { s ->
                    if (s.started) {
                        val pcm = concat(s.all)
                        listener.onTalkEnd(s.id, s.sender, s.samples * 1000 / Recorder.SAMPLE_RATE, pcm)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("Player", "playback loop died", e)
        } finally {
            runCatching { track.stop() }
            track.release()
        }
    }

    private fun writeFully(pcm: ShortArray) {
        var off = 0
        while (off < pcm.size && running) {
            val n = track.write(pcm, off, pcm.size - off)
            if (n <= 0) break
            off += n
        }
    }

    private fun concat(parts: List<ShortArray>): ShortArray {
        val out = ShortArray(parts.sumOf { it.size })
        var off = 0
        for (p in parts) { System.arraycopy(p, 0, out, off, p.size); off += p.size }
        return out
    }

    companion object {
        private const val JITTER_MS = 450L
        private const val STALL_MS = 2500L
        private const val MAX_KEEP_SAMPLES = Recorder.SAMPLE_RATE * 90L // replay keeps up to 90 s
    }
}

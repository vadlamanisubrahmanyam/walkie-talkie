package com.subbu.pocketptt

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.subbu.pocketptt.audio.AdpcmEncoder
import com.subbu.pocketptt.audio.Player
import com.subbu.pocketptt.audio.Recorder
import com.subbu.pocketptt.net.Frame
import com.subbu.pocketptt.net.InternetLink
import com.subbu.pocketptt.net.LinkState
import com.subbu.pocketptt.net.NearbyLink
import com.subbu.pocketptt.net.Peer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.random.Random

data class LogEntry(val id: String, val who: String, val time: Long, val durationMs: Long, val mine: Boolean, val canReplay: Boolean)

data class RadioState(
    val channel: SavedChannel? = null,
    val internet: LinkState = LinkState.OFF,
    val internetDetail: String? = null,
    val nearby: LinkState = LinkState.OFF,
    val nearbyDetail: String? = null,
    val internetPeers: List<Peer> = emptyList(),
    val nearbyPeers: List<Peer> = emptyList(),
    val talking: Boolean = false,
    val speaker: String? = null,
    val log: List<LogEntry> = emptyList(),
)

/**
 * The radio: owns the microphone, the speaker and both links. Lives in the app
 * process; [PttService] keeps that process alive (and on the air) in the background.
 *
 * Whatever arrives on one link is forwarded to the other, so a phone that has
 * both internet and nearby turned on bridges offline phones around it into the
 * internet channel.
 */
object Radio {
    private val _state = MutableStateFlow(RadioState())
    val state: StateFlow<RadioState> = _state.asStateFlow()

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private var myId = ""
    private var myName = ""

    private var internet: InternetLink? = null
    private var nearby: NearbyLink? = null
    private var player: Player? = null
    private var recorder: Recorder? = null
    private var tone: ToneGenerator? = null

    private val seen = LinkedHashSet<String>()
    private val clips = LinkedHashMap<String, ShortArray>()
    private var talkStartedAt = 0L
    private var talkMsgId = ""

    val micLevel: Float get() = recorder?.level ?: 0f

    // --- lifecycle ---------------------------------------------------------

    fun connect(context: Context, channel: SavedChannel, useInternet: Boolean, useNearby: Boolean) {
        app = context.applicationContext
        val prefs = Prefs(app)
        if (_state.value.channel?.code == channel.code) {
            setInternet(useInternet)
            setNearby(useNearby)
            return
        }
        disconnect()
        myId = prefs.deviceId
        myName = prefs.userName.ifBlank { "Me" }
        _state.value = RadioState(channel = channel)
        player = Player(playerListener)
        tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull()
        if (useInternet) setInternet(true)
        if (useNearby) setNearby(true)
        ContextCompat.startForegroundService(app, Intent(app, PttService::class.java))
    }

    fun disconnect() {
        if (_state.value.channel == null) return
        stopTalk()
        internet?.stop(); internet = null
        nearby?.stop(); nearby = null
        player?.release(); player = null
        tone?.release(); tone = null
        synchronized(seen) { seen.clear() }
        synchronized(clips) { clips.clear() }
        _state.value = RadioState()
        if (::app.isInitialized) app.stopService(Intent(app, PttService::class.java))
    }

    fun setInternet(on: Boolean) {
        val ch = _state.value.channel ?: return
        if (on && internet == null) {
            internet = InternetLink(ch.code, myId, myName, internetCallbacks).also { it.start() }
        } else if (!on && internet != null) {
            internet?.stop(); internet = null
            _state.update { it.copy(internet = LinkState.OFF, internetDetail = null, internetPeers = emptyList()) }
        }
    }

    fun setNearby(on: Boolean) {
        val ch = _state.value.channel ?: return
        if (on && nearby == null) {
            nearby = runCatching { NearbyLink(app, ch.code, myId, myName, nearbyCallbacks).also { it.start() } }
                .onFailure { e -> _state.update { it.copy(nearby = LinkState.ERROR, nearbyDetail = "Nearby unavailable: ${e.message}") } }
                .getOrNull()
        } else if (!on && nearby != null) {
            nearby?.stop(); nearby = null
            _state.update { it.copy(nearby = LinkState.OFF, nearbyDetail = null, nearbyPeers = emptyList()) }
        }
    }

    // --- talking -----------------------------------------------------------

    /** Returns false if the microphone could not be opened. */
    fun startTalk(): Boolean {
        if (_state.value.channel == null || recorder != null) return false
        val msgId = "m" + System.currentTimeMillis().toString(36) + Random.nextInt(1000, 9999)
        talkMsgId = msgId
        player?.paused = true
        val rec = Recorder { seq, adpcm, last ->
            val frame = Frame(msgId, myId, myName, seq, last, adpcm)
            synchronized(seen) { seen.add(frame.key) }
            internet?.send(frame)
            nearby?.send(frame)
        }
        if (!rec.start()) {
            player?.paused = false
            return false
        }
        recorder = rec
        talkStartedAt = System.currentTimeMillis()
        _state.update { it.copy(talking = true) }
        main.removeCallbacks(autoStop)
        main.postDelayed(autoStop, MAX_TALK_MS)
        return true
    }

    fun stopTalk() {
        val rec = recorder ?: return
        recorder = null
        main.removeCallbacks(autoStop)
        rec.stop()
        player?.paused = false
        tone?.startTone(ToneGenerator.TONE_PROP_ACK, 120)
        val dur = System.currentTimeMillis() - talkStartedAt
        addLog(LogEntry(talkMsgId, "You", talkStartedAt, dur, mine = true, canReplay = false))
        _state.update { it.copy(talking = false) }
    }

    private val autoStop = Runnable { stopTalk() }

    fun replay(id: String) {
        val pcm = synchronized(clips) { clips[id] } ?: return
        player?.replay(pcm)
    }

    // --- incoming ------------------------------------------------------------

    private fun onIncoming(frame: Frame, fromNearby: String?) {
        if (frame.senderId == myId) return
        synchronized(seen) {
            if (!seen.add(frame.key)) return
            if (seen.size > 5000) seen.remove(seen.first())
        }
        // Bridge between the two links (duplicates are dropped by the `seen` check on every phone).
        if (fromNearby != null) {
            if (frame.ttl > 0) nearby?.send(frame.withTtl(frame.ttl - 1), exceptEndpoint = fromNearby)
            internet?.send(frame)
        } else {
            nearby?.send(frame.withTtl(Frame.MAX_TTL - 1))
        }
        player?.push(frame.msgId, frame.senderName, AdpcmEncoder.decode(frame.audio), frame.last)
    }

    private val playerListener = object : Player.Listener {
        override fun onTalkStart(msgId: String, sender: String) {
            _state.update { it.copy(speaker = sender) }
        }

        override fun onTalkEnd(msgId: String, sender: String, durationMs: Long, pcm: ShortArray) {
            synchronized(clips) {
                clips[msgId] = pcm
                while (clips.size > MAX_CLIPS) clips.remove(clips.keys.first())
            }
            tone?.startTone(ToneGenerator.TONE_PROP_ACK, 120)
            addLog(LogEntry(msgId, sender, System.currentTimeMillis() - durationMs, durationMs, mine = false, canReplay = true))
            _state.update { it.copy(speaker = null) }
        }
    }

    private fun addLog(e: LogEntry) {
        val keep = synchronized(clips) { clips.keys.toSet() }
        _state.update { s ->
            val log = (listOf(e) + s.log).take(30).map { it.copy(canReplay = !it.mine && it.id in keep) }
            s.copy(log = log)
        }
    }

    private val internetCallbacks = object : InternetLink.Callbacks {
        override fun onFrame(frame: Frame) = onIncoming(frame, null)
        override fun onState(state: LinkState, detail: String?) =
            _state.update { it.copy(internet = state, internetDetail = detail) }
        override fun onMembers(members: List<Peer>) = _state.update { it.copy(internetPeers = members) }
    }

    private val nearbyCallbacks = object : NearbyLink.Callbacks {
        override fun onFrame(frame: Frame, fromEndpoint: String) = onIncoming(frame, fromEndpoint)
        override fun onState(state: LinkState, detail: String?) =
            _state.update { it.copy(nearby = state, nearbyDetail = detail) }
        override fun onPeers(peers: List<Peer>) = _state.update { it.copy(nearbyPeers = peers) }
    }

    private const val MAX_TALK_MS = 120_000L
    private const val MAX_CLIPS = 10
}

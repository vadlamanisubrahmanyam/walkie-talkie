package com.subbu.pocketptt.net

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Live push-to-talk over the internet (Wi-Fi or mobile data) through the
 * Firebase Realtime Database REST API — no Firebase SDK, no google-services.json.
 *
 * Layout under /ch/{code}:
 *   info            { name }
 *   m/{deviceId}    { n: name, t: lastSeen }          presence
 *   tx/{msgId}      { n, f, t, e, c: { s0000: b64 } }  one transmission, written
 *                                                       block by block while talking
 *
 * Listeners hold one Server-Sent-Events stream on /ch/{code}, so a block reaches
 * the other phones roughly half a second after it is spoken.
 */
class InternetLink(
    private val code: String,
    private val myId: String,
    private val myName: String,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onFrame(frame: Frame)
        fun onState(state: LinkState, detail: String?)
        fun onMembers(members: List<Peer>)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val outbox = Channel<Frame>(Channel.UNLIMITED)
    @Volatile private var sseCall: Call? = null

    private class Tx(var name: String = "", var from: String = "", var t: Long = 0, var stale: Boolean = false)
    private val txs = HashMap<String, Tx>()
    private val members = HashMap<String, Pair<String, Long>>()

    fun start() {
        callbacks.onState(LinkState.CONNECTING, null)
        scope.launch { listenLoop() }
        scope.launch { uploadLoop() }
        scope.launch { heartbeatLoop() }
    }

    fun send(frame: Frame) {
        outbox.trySend(frame)
    }

    fun stop() {
        sseCall?.cancel()
        // Best effort: remove our presence so others see us leave.
        val url = "$BASE/ch/$code/m/$myId.json"
        Thread { runCatching { http.newCall(Request.Builder().url(url).delete().build()).execute().close() } }.start()
        scope.cancel()
        outbox.close()
    }

    // --- sending -------------------------------------------------------------

    private suspend fun uploadLoop() {
        for (first in outbox) {
            val batch = mutableListOf(first)
            while (batch.size < 12) batch += outbox.tryReceive().getOrNull() ?: break
            val patch = JSONObject()
            for (f in batch) {
                val p = "tx/${f.msgId}"
                patch.put("$p/n", f.senderName)
                patch.put("$p/f", f.senderId)
                if (f.seq == 0) patch.put("$p/t", JSONObject().put(".sv", "timestamp"))
                if (f.audio.isNotEmpty()) {
                    patch.put("$p/c/s${f.seq.toString().padStart(4, '0')}", Base64.encodeToString(f.audio, Base64.NO_WRAP))
                }
                if (f.last) patch.put("$p/e", true)
            }
            var attempt = 0
            while (scope.isActive) {
                val ok = runCatching { request("PATCH", "$BASE/ch/$code.json", patch.toString()) }
                    .onFailure { Log.w(TAG, "upload failed", it) }
                    .isSuccess
                if (ok || ++attempt >= 4) break
                delay(400L * attempt)
            }
        }
    }

    private suspend fun heartbeatLoop() {
        while (scope.isActive) {
            runCatching {
                val body = JSONObject().put("n", myName).put("t", JSONObject().put(".sv", "timestamp"))
                request("PUT", "$BASE/ch/$code/m/$myId.json", body.toString())
            }
            delay(45_000)
            prune()
        }
    }

    /** Old transmissions are deleted by whichever phone notices them, keeping the stream light. */
    private fun prune() {
        val now = System.currentTimeMillis()
        val old = synchronized(txs) { txs.filter { it.value.t in 1 until now - TX_KEEP_MS }.keys.toList() }
        val oldMembers = synchronized(members) { members.filter { it.value.second in 1 until now - 3 * 86_400_000L }.keys.toList() }
        if (old.isEmpty() && oldMembers.isEmpty()) return
        val patch = JSONObject()
        old.forEach { patch.put("tx/$it", JSONObject.NULL) }
        oldMembers.forEach { patch.put("m/$it", JSONObject.NULL) }
        runCatching { request("PATCH", "$BASE/ch/$code.json", patch.toString()) }
        synchronized(txs) { old.forEach { txs.remove(it) } }
    }

    private fun request(method: String, url: String, body: String?): String {
        val rb = body?.toRequestBody(JSON)
        val req = Request.Builder().url(url).method(method, rb).build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code == 401 || resp.code == 403) {
                callbacks.onState(LinkState.ERROR, RULES_HINT)
                throw IOException("HTTP ${resp.code}")
            }
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: $text")
            return text
        }
    }

    // --- receiving -------------------------------------------------------------

    private suspend fun listenLoop() {
        var backoff = 1000L
        while (scope.isActive) {
            try {
                withContext(Dispatchers.IO) { stream() }
                backoff = 1000L
            } catch (e: Exception) {
                if (!scope.isActive) return
                Log.w(TAG, "stream dropped", e)
                callbacks.onState(LinkState.CONNECTING, "Reconnecting…")
            }
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(15_000)
        }
    }

    private fun stream() {
        val req = Request.Builder()
            .url("$BASE/ch/$code.json")
            .header("Accept", "text/event-stream")
            .build()
        val call = sseHttp.newCall(req)
        sseCall = call
        call.execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) {
                callbacks.onState(LinkState.ERROR, RULES_HINT)
                throw IOException("HTTP ${resp.code}")
            }
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val src = resp.body!!.source()
            var event = ""
            while (true) {
                val line = src.readUtf8Line() ?: throw IOException("stream closed")
                when {
                    line.startsWith("event:") -> event = line.substring(6).trim()
                    line.startsWith("data:") -> {
                        val data = line.substring(5).trim()
                        when (event) {
                            "put", "patch" -> runCatching { onEvent(event, JSONObject(data)) }
                                .onFailure { Log.w(TAG, "bad event", it) }
                            "cancel", "auth_revoked" -> {
                                callbacks.onState(LinkState.ERROR, RULES_HINT)
                                throw IOException("stream cancelled: $data")
                            }
                        }
                    }
                }
            }
        }
    }

    private fun onEvent(type: String, json: JSONObject) {
        val path = json.optString("path", "/")
        val data = json.opt("data")
        val snapshot = type == "put" && path == "/"
        val leaves = ArrayList<Pair<List<String>, Any?>>()
        flatten(path.split('/').filter { it.isNotEmpty() }, data, leaves)

        class Update(val id: String) {
            val chunks = sortedMapOf<Int, String>()
            var ended = false
        }
        val updates = LinkedHashMap<String, Update>()
        var membersChanged = false

        for ((seg, v) in leaves) {
            when (seg.firstOrNull()) {
                "tx" -> {
                    val id = seg.getOrNull(1) ?: continue
                    if (v == null || v == JSONObject.NULL) {
                        if (seg.size == 2) synchronized(txs) { txs.remove(id) }
                        continue
                    }
                    val tx = synchronized(txs) { txs.getOrPut(id) { Tx(stale = snapshot) } }
                    when (seg.getOrNull(2)) {
                        "n" -> tx.name = v.toString()
                        "f" -> tx.from = v.toString()
                        "t" -> tx.t = (v as? Number)?.toLong() ?: 0
                        "e" -> updates.getOrPut(id) { Update(id) }.ended = true
                        "c" -> {
                            val seq = seg.getOrNull(3)?.removePrefix("s")?.toIntOrNull() ?: continue
                            updates.getOrPut(id) { Update(id) }.chunks[seq] = v.toString()
                        }
                    }
                }
                "m" -> {
                    val dev = seg.getOrNull(1) ?: continue
                    synchronized(members) {
                        if (v == null || v == JSONObject.NULL) {
                            if (seg.size == 2) members.remove(dev)
                        } else {
                            val cur = members[dev] ?: ("" to 0L)
                            when (seg.getOrNull(2)) {
                                "n" -> members[dev] = v.toString() to cur.second
                                "t" -> members[dev] = cur.first to ((v as? Number)?.toLong() ?: 0L)
                            }
                        }
                    }
                    membersChanged = true
                }
            }
        }

        if (snapshot) {
            callbacks.onState(LinkState.ONLINE, null)
            scope.launch { prune() }
        }
        if (membersChanged || snapshot) publishMembers()
        if (snapshot) return // history: never play what was said before we tuned in

        for (u in updates.values) {
            val tx = synchronized(txs) { txs[u.id] } ?: continue
            if (tx.stale || tx.from == myId || tx.from.isEmpty()) continue
            val seqs = u.chunks.keys.toList()
            if (seqs.isEmpty() && u.ended) {
                callbacks.onFrame(Frame(u.id, tx.from, tx.name, Int.MAX_VALUE, true, ByteArray(0)))
            }
            for ((i, seq) in seqs.withIndex()) {
                val audio = runCatching { Base64.decode(u.chunks[seq], Base64.NO_WRAP) }.getOrNull() ?: continue
                val last = u.ended && i == seqs.lastIndex
                callbacks.onFrame(Frame(u.id, tx.from, tx.name, seq, last, audio))
            }
        }
    }

    private fun publishMembers() {
        val now = System.currentTimeMillis()
        val list = synchronized(members) {
            members.filter { (id, v) -> id != myId && v.second > now - ONLINE_MS }
                .map { (id, v) -> Peer(id, v.first.ifEmpty { "?" }, "internet") }
        }
        callbacks.onMembers(list)
    }

    /** Turns `{"a/b": {"c": 1}}` at path [prefix] into leaves (prefix+a,b,c) -> 1. */
    private fun flatten(prefix: List<String>, v: Any?, out: MutableList<Pair<List<String>, Any?>>) {
        when (v) {
            is JSONObject -> {
                if (v.length() == 0) out += prefix to null
                for (k in v.keys()) flatten(prefix + k.split('/').filter { it.isNotEmpty() }, v.opt(k), out)
            }
            is JSONArray -> for (i in 0 until v.length()) flatten(prefix + i.toString(), v.opt(i), out)
            else -> out += prefix to v
        }
    }

    companion object {
        private const val TAG = "InternetLink"
        const val BASE = "https://walkie-talkie-6f866-default-rtdb.asia-southeast1.firebasedatabase.app"
        private const val TX_KEEP_MS = 10 * 60_000L
        private const val ONLINE_MS = 3 * 60_000L
        const val RULES_HINT = "Firebase refused access. Publish database.rules.json in the Firebase console (see README)."
        private val JSON = "application/json; charset=utf-8".toMediaType()

        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        // Firebase sends a keep-alive at least every 30 s; anything longer means the link died.
        private val sseHttp: OkHttpClient = http.newBuilder()
            .readTimeout(75, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()

        /** Returns the channel name, or null if no channel has this code. */
        fun lookupChannel(code: String): String? {
            val req = Request.Builder().url("$BASE/ch/$code/info.json").build()
            http.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) throw IOException(RULES_HINT)
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val text = resp.body?.string().orEmpty().trim()
                if (text == "null" || text.isEmpty()) return null
                return JSONObject(text).optString("name").ifEmpty { code }
            }
        }

        fun createChannel(code: String, name: String) {
            val body = JSONObject().put("name", name).put("created", JSONObject().put(".sv", "timestamp"))
            val req = Request.Builder().url("$BASE/ch/$code/info.json")
                .put(body.toString().toRequestBody(JSON)).build()
            http.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) throw IOException(RULES_HINT)
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            }
        }
    }
}

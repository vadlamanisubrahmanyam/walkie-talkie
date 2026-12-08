package com.subbu.pocketptt.net

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline push-to-talk between phones in range (roughly 30–100 m), with no
 * internet, SIM or router: Google Nearby Connections picks Bluetooth, BLE,
 * Wi-Fi Direct / hotspot or a shared Wi-Fi network by itself.
 *
 * Every phone both advertises and discovers. Phones on the same channel code
 * connect to each other in a mesh (P2P_CLUSTER) and blocks are relayed a few
 * hops, so a phone in the middle extends the range.
 */
class NearbyLink(
    context: Context,
    private val code: String,
    private val myId: String,
    private val myName: String,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onFrame(frame: Frame, fromEndpoint: String)
        fun onState(state: LinkState, detail: String?)
        fun onPeers(peers: List<Peer>)
    }

    private val client = Nearby.getConnectionsClient(context.applicationContext)
    private val main = Handler(Looper.getMainLooper())
    private val connected = ConcurrentHashMap<String, Peer>()   // endpointId -> peer
    private val pending = ConcurrentHashMap<String, String>()   // endpointId -> their deviceId
    @Volatile private var running = false

    private val myEndpointName = "$code|$myId|${myName.take(20)}"

    private fun parse(endpointName: String): Triple<String, String, String>? {
        val parts = endpointName.split('|', limit = 3)
        if (parts.size < 3) return null
        return Triple(parts[0], parts[1], parts[2])
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            val frame = Frame.fromBytes(bytes) ?: return
            callbacks.onFrame(frame, endpointId)
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {}
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            val p = parse(info.endpointName)
            if (p == null || p.first != code) {
                client.rejectConnection(endpointId)
                return
            }
            pending[endpointId] = p.second
            names[endpointId] = p.third
            client.acceptConnection(endpointId, payloadCallback)
                .addOnFailureListener { Log.w(TAG, "accept failed", it) }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            val theirId = pending.remove(endpointId)
            if (result.status.statusCode == ConnectionsStatusCodes.STATUS_OK) {
                connected[endpointId] = Peer(theirId ?: endpointId, nameOf(endpointId), "nearby")
                publish()
            }
        }

        override fun onDisconnected(endpointId: String) {
            connected.remove(endpointId)
            publish()
        }
    }

    private val names = ConcurrentHashMap<String, String>()
    private fun nameOf(endpointId: String) = names[endpointId] ?: "Nearby"

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val p = parse(info.endpointName) ?: return
            if (p.first != code || p.second == myId) return
            names[endpointId] = p.third
            // Only one side dials, to avoid crossed connection attempts; the other
            // side dials too if nothing happened after a few seconds.
            val delayMs = if (myId < p.second) 0L else 6_000L
            main.postDelayed({ dial(endpointId) }, delayMs)
        }

        override fun onEndpointLost(endpointId: String) {}
    }

    private fun dial(endpointId: String) {
        if (!running || connected.containsKey(endpointId) || pending.containsKey(endpointId)) return
        client.requestConnection(myEndpointName, endpointId, lifecycle)
            .addOnFailureListener { e ->
                Log.w(TAG, "requestConnection failed", e)
                if (running && !connected.containsKey(endpointId)) main.postDelayed({ dial(endpointId) }, 8_000)
            }
    }

    fun start() {
        running = true
        callbacks.onState(LinkState.CONNECTING, "Searching for phones nearby…")
        val strategy = Strategy.P2P_CLUSTER
        client.startAdvertising(myEndpointName, SERVICE_ID, lifecycle, AdvertisingOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { e -> fail("Advertising failed", e) }
        client.startDiscovery(SERVICE_ID, discovery, DiscoveryOptions.Builder().setStrategy(strategy).build())
            .addOnSuccessListener { publish() }
            .addOnFailureListener { e -> fail("Discovery failed", e) }
    }

    private fun fail(what: String, e: Exception) {
        Log.w(TAG, what, e)
        val msg = e.message.orEmpty()
        val hint = when {
            msg.contains("8034") || msg.contains("MISSING_PERMISSION") -> "Allow Nearby devices / Location permission."
            msg.contains("8001") || msg.contains("ALREADY") -> null
            else -> "Turn on Bluetooth, Wi-Fi and Location, then retry. ($msg)"
        }
        if (hint != null) callbacks.onState(LinkState.ERROR, "$what. $hint")
    }

    fun send(frame: Frame, exceptEndpoint: String? = null) {
        val targets = connected.keys.filter { it != exceptEndpoint }
        if (targets.isEmpty()) return
        client.sendPayload(targets, Payload.fromBytes(frame.toBytes()))
    }

    fun stop() {
        running = false
        main.removeCallbacksAndMessages(null)
        runCatching {
            client.stopAdvertising()
            client.stopDiscovery()
            client.stopAllEndpoints()
        }
        connected.clear()
        callbacks.onState(LinkState.OFF, null)
    }

    private fun publish() {
        val peers = connected.values.toList()
        callbacks.onPeers(peers)
        callbacks.onState(
            LinkState.ONLINE,
            if (peers.isEmpty()) "Searching for phones nearby…" else "${peers.size} phone(s) in range",
        )
    }

    companion object {
        private const val TAG = "NearbyLink"
        private const val SERVICE_ID = "com.subbu.pocketptt.radio"
    }
}

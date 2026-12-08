package com.subbu.pocketptt.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.subbu.pocketptt.Accent
import com.subbu.pocketptt.Bg
import com.subbu.pocketptt.Panel
import com.subbu.pocketptt.Prefs
import com.subbu.pocketptt.Radio
import com.subbu.pocketptt.SavedChannel
import com.subbu.pocketptt.net.InternetLink
import com.subbu.pocketptt.net.LinkState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Muted = Color(0xFF8FA3B3)
private val Ok = Color(0xFF4CD08A)
private val Warn = Color(0xFFFFC14D)
private val Bad = Color(0xFFFF5A5A)

// --- name ----------------------------------------------------------------------

@Composable
fun NameScreen(initial: String, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    Column(
        Modifier.fillMaxSize().background(Bg).padding(28.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("PocketPTT", color = Accent, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Walkie-talkie for phones without a SIM: talks over Wi-Fi or mobile data, " +
                "or directly phone-to-phone nearby when there is no internet at all.",
            color = Muted,
        )
        Spacer(Modifier.height(28.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(20) },
            label = { Text("Your name (others see this)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = { onDone(name) }, enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("Continue")
        }
    }
}

// --- home ------------------------------------------------------------------------

@Composable
fun HomeScreen(prefs: Prefs, userName: String, onRename: (String) -> Unit, onOpen: (SavedChannel) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var channels by remember { mutableStateOf(prefs.channels) }
    var dialog by remember { mutableStateOf<String?>(null) } // "create" | "join" | "rename"
    var busy by remember { mutableStateOf(false) }
    val live by Radio.state.collectAsStateWithLifecycle()

    fun save(ch: SavedChannel) {
        channels = listOf(ch) + channels.filter { it.code != ch.code }
        prefs.channels = channels
    }

    Scaffold(
        containerColor = Bg,
        topBar = {
            TopAppBar(
                title = { Text("PocketPTT", fontWeight = FontWeight.Bold) },
                actions = {
                    TextButton(onClick = { dialog = "rename" }) { Text(userName, color = Accent) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).fillMaxSize()) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { dialog = "create" }, modifier = Modifier.weight(1f), enabled = !busy) {
                    Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("New channel")
                }
                OutlinedButton(onClick = { dialog = "join" }, modifier = Modifier.weight(1f), enabled = !busy) {
                    Text("Join with code")
                }
            }
            Spacer(Modifier.height(18.dp))
            if (channels.isEmpty()) {
                Text(
                    "No channels yet.\n\nOne person taps New channel and shares the 6-letter code. " +
                        "Everyone else taps Join with code. Then hold the big button to talk.",
                    color = Muted,
                )
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(channels, key = { it.code }) { ch ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Panel),
                        modifier = Modifier.fillMaxWidth().clickable { onOpen(ch) },
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(ch.name, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                                Text(
                                    "Code ${ch.code}" + if (live.channel?.code == ch.code) "  ·  ON AIR" else "",
                                    color = if (live.channel?.code == ch.code) Ok else Muted,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            IconButton(onClick = { shareCode(ctx, ch) }) { Icon(Icons.Filled.Share, "Share code") }
                            IconButton(onClick = {
                                if (live.channel?.code == ch.code) Radio.disconnect()
                                channels = channels.filter { it.code != ch.code }
                                prefs.channels = channels
                            }) { Icon(Icons.Filled.Delete, "Remove") }
                        }
                    }
                }
            }
        }
    }

    when (dialog) {
        "rename" -> TextDialog("Your name", userName, "Save", maxLen = 20, onDismiss = { dialog = null }) {
            onRename(it); dialog = null
            Toast.makeText(ctx, "New name is used next time you open a channel", Toast.LENGTH_SHORT).show()
        }
        "create" -> TextDialog("Channel name", "", "Create", maxLen = 30, onDismiss = { dialog = null }) { name ->
            dialog = null
            busy = true
            scope.launch {
                val code = Prefs.newCode()
                val ch = SavedChannel(code, name.trim().ifEmpty { "Channel" })
                val err = withContext(Dispatchers.IO) { runCatching { InternetLink.createChannel(code, ch.name) }.exceptionOrNull() }
                busy = false
                save(ch)
                if (err != null) {
                    // Still usable offline (Nearby mode needs no server); the code just isn't registered online.
                    Toast.makeText(ctx, "Offline: channel saved for Nearby use only (${err.message})", Toast.LENGTH_LONG).show()
                }
                onOpen(ch)
            }
        }
        "join" -> TextDialog("6-letter channel code", "", "Join", maxLen = 6, code = true, onDismiss = { dialog = null }) { raw ->
            val code = Prefs.normalizeCode(raw)
            dialog = null
            if (code.length != 6) {
                Toast.makeText(ctx, "Codes have 6 letters/numbers", Toast.LENGTH_SHORT).show()
                return@TextDialog
            }
            busy = true
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { InternetLink.lookupChannel(code) } }
                busy = false
                result.onSuccess { name ->
                    if (name == null) {
                        Toast.makeText(ctx, "No channel with code $code", Toast.LENGTH_LONG).show()
                    } else {
                        val ch = SavedChannel(code, name); save(ch); onOpen(ch)
                    }
                }.onFailure {
                    // No internet: join anyway, for Nearby (offline) use.
                    val ch = SavedChannel(code, "Channel $code"); save(ch); onOpen(ch)
                    Toast.makeText(ctx, "No internet — joined for Nearby use", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

private fun shareCode(ctx: android.content.Context, ch: SavedChannel) {
    val text = "Join my PocketPTT walkie-talkie channel \"${ch.name}\" with code: ${ch.code}"
    ctx.startActivity(
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share code"),
    )
}

@Composable
private fun TextDialog(
    title: String,
    initial: String,
    confirm: String,
    maxLen: Int,
    code: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = (if (code) it.uppercase() else it).take(maxLen) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = if (code) KeyboardCapitalization.Characters else KeyboardCapitalization.Words,
                ),
                textStyle = if (code) MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(value) }, enabled = value.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// --- channel ---------------------------------------------------------------------

private fun nearbyPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 33 -> arrayOf(
        Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE,
        Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.NEARBY_WIFI_DEVICES,
    )
    Build.VERSION.SDK_INT >= 31 -> arrayOf(
        Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE,
        Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION,
    )
    else -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
}

@Composable
fun ChannelScreen(channel: SavedChannel, prefs: Prefs, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val s by Radio.state.collectAsStateWithLifecycle()
    var useInternet by remember { mutableStateOf(prefs.useInternet) }
    var useNearby by remember { mutableStateOf(prefs.useNearby) }
    var tapToTalk by remember { mutableStateOf(prefs.tapToTalk) }

    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    fun hasNearbyPerms() = nearbyPermissions().all { granted(it) }

    val nearbyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasNearbyPerms()) {
            useNearby = true; prefs.useNearby = true; Radio.setNearby(true)
        } else {
            Toast.makeText(ctx, "Nearby mode needs the Nearby devices / Location permission", Toast.LENGTH_LONG).show()
        }
    }
    val startLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            Toast.makeText(ctx, "Without the microphone you can listen but not talk", Toast.LENGTH_LONG).show()
        }
        Radio.connect(ctx, channel, useInternet, useNearby && hasNearbyPerms())
    }

    LaunchedEffect(channel.code) {
        val needed = buildList {
            if (!granted(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isEmpty()) Radio.connect(ctx, channel, useInternet, useNearby && hasNearbyPerms())
        else startLauncher.launch(needed.toTypedArray())
    }

    // Turned off from the notification: go back to the channel list.
    var wasOn by remember { mutableStateOf(false) }
    LaunchedEffect(s.channel) {
        if (s.channel?.code == channel.code) wasOn = true else if (wasOn) onBack()
    }

    BackHandler { onBack() }

    Scaffold(
        containerColor = Bg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(channel.name, fontWeight = FontWeight.Bold)
                        Text("Code ${channel.code}", color = Muted, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { shareCode(ctx, channel) }) { Icon(Icons.Filled.Share, "Share code") }
                    TextButton(onClick = { Radio.disconnect(); onBack() }) { Text("Turn off", color = Bad) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).fillMaxSize()) {
            LinkRow(
                title = "Internet (Wi-Fi / data)",
                state = s.internet,
                detail = s.internetDetail ?: when (s.internet) {
                    LinkState.ONLINE -> "${s.internetPeers.size} other(s) online"
                    LinkState.CONNECTING -> "Connecting…"
                    else -> "Off"
                },
                checked = useInternet,
            ) { on ->
                useInternet = on; prefs.useInternet = on; Radio.setInternet(on)
            }
            Spacer(Modifier.height(8.dp))
            LinkRow(
                title = "Nearby (no internet needed)",
                state = s.nearby,
                detail = s.nearbyDetail ?: if (useNearby) "Starting…" else "Bluetooth / Wi-Fi Direct, ~50 m",
                checked = useNearby,
            ) { on ->
                if (on && !hasNearbyPerms()) {
                    nearbyLauncher.launch(nearbyPermissions())
                } else {
                    useNearby = on; prefs.useNearby = on; Radio.setNearby(on)
                }
            }

            val people = (s.internetPeers + s.nearbyPeers).distinctBy { it.id }
            Spacer(Modifier.height(10.dp))
            Text(
                if (people.isEmpty()) "Nobody else on the channel right now"
                else "On channel: " + people.joinToString(", ") { it.name },
                color = Muted, fontSize = 13.sp,
            )

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        when {
                            s.talking -> "You are on the air"
                            s.speaker != null -> "${s.speaker} is talking…"
                            s.channel == null -> "Connecting…"
                            else -> "Listening"
                        },
                        color = if (s.talking) Bad else if (s.speaker != null) Ok else Muted,
                        fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(22.dp))
                    PttButton(talking = s.talking, enabled = s.channel != null, tapToTalk = tapToTalk) { wantTalk ->
                        if (wantTalk) {
                            if (!granted(Manifest.permission.RECORD_AUDIO)) {
                                startLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                false
                            } else {
                                Radio.startTalk().also { ok ->
                                    if (!ok) Toast.makeText(ctx, "Microphone busy or unavailable", Toast.LENGTH_SHORT).show()
                                }
                            }
                        } else {
                            Radio.stopTalk(); false
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Tap to talk (hands-free)", color = Muted, fontSize = 14.sp)
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = tapToTalk, onCheckedChange = { tapToTalk = it; prefs.tapToTalk = it })
                    }
                }
            }

            if (s.log.isNotEmpty()) {
                Text("Recent", color = Muted, fontSize = 13.sp)
                LazyColumn(Modifier.height(150.dp)) {
                    items(s.log, key = { it.id + it.mine }) { e ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${timeFmt.format(Date(e.time))}  ${e.who}  ·  ${(e.durationMs + 500) / 1000}s",
                                color = if (e.mine) Muted else Color.White,
                                modifier = Modifier.weight(1f),
                            )
                            if (e.canReplay) {
                                IconButton(onClick = { Radio.replay(e.id) }) { Icon(Icons.Filled.PlayArrow, "Replay") }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

@Composable
private fun LinkRow(title: String, state: LinkState, detail: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    val dot = when (state) {
        LinkState.ONLINE -> Ok
        LinkState.CONNECTING -> Warn
        LinkState.ERROR -> Bad
        LinkState.OFF -> Muted
    }
    Row(
        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(if (checked) dot else Muted, CircleShape))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, color = if (state == LinkState.ERROR) Bad else Muted, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onToggle)
    }
}

/**
 * The big round button. Hold-to-talk by default; in tap mode one tap starts and
 * the next tap stops. [onTalk] returns whether talking actually started.
 */
@Composable
private fun PttButton(talking: Boolean, enabled: Boolean, tapToTalk: Boolean, onTalk: (Boolean) -> Boolean) {
    var level by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(talking) {
        while (talking) {
            level = Radio.micLevel
            delay(80)
        }
        level = 0f
    }
    val currentTalking by androidx.compose.runtime.rememberUpdatedState(talking)
    val color = if (talking) Bad else Accent
    Box(
        Modifier
            .size(220.dp)
            .scale(if (talking) 1.04f + level * 0.12f else 1f)
            .background(color.copy(alpha = if (enabled) 1f else 0.4f), CircleShape)
            .border(6.dp, Color.White.copy(alpha = 0.15f), CircleShape)
            .pointerInput(enabled, tapToTalk) {
                if (!enabled) return@pointerInput
                if (tapToTalk) {
                    detectTapGestures(onTap = { onTalk(!currentTalking) })
                } else {
                    detectTapGestures(onPress = {
                        if (onTalk(true)) {
                            tryAwaitRelease()
                            onTalk(false)
                        }
                    })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            when {
                talking && tapToTalk -> "TAP\nTO SEND"
                talking -> "RELEASE\nTO SEND"
                tapToTalk -> "TAP\nTO TALK"
                else -> "HOLD\nTO TALK"
            },
            color = Color.Black, fontWeight = FontWeight.Black, fontSize = 22.sp, textAlign = TextAlign.Center,
        )
    }
}

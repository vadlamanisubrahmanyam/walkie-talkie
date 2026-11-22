import React, { useEffect, useState, useRef, useCallback } from "react";
import { View, Text, FlatList, Pressable, StyleSheet, Alert, Share } from "react-native";
import PTTButton from "../components/PTTButton";
import {
  hasMicPermission,
  requestMicPermission,
  startRecording,
  stopRecording,
  cancelRecording,
  enqueueClip,
  clearPlaybackQueue,
  setPlaybackListener,
  MAX_CLIP_MS,
  CLIP_MIME_TYPE,
} from "../services/audioService";
import { sendClip, listenToClips } from "../services/firestoreService";
import { friendlyFirebaseError } from "../utils/firebaseErrors";
import { withTimeout } from "../utils/withTimeout";

// Clips older than this are history, never auto-played (e.g. after a
// reconnect the listener may deliver clips sent while you were offline).
const AUTOPLAY_MAX_AGE_MS = 2 * 60 * 1000;

function formatTime(ts) {
  const d = ts?.toDate ? ts.toDate() : null;
  if (!d) return "";
  return d.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
}

export default function ChannelScreen({ route }) {
  const { channel, userName, deviceId } = route.params;

  const [clips, setClips] = useState([]);
  const [listenError, setListenError] = useState(null);
  const [nowPlaying, setNowPlaying] = useState(null);
  const [hint, setHint] = useState(null);
  const [micGranted, setMicGranted] = useState(null);

  // mode: idle | starting | recording | sending. Kept in a ref as well as
  // state because press events arrive faster than React re-renders.
  const [mode, setMode] = useState("idle");
  const modeRef = useRef("idle");
  const pressedRef = useRef(false);
  const startedAtRef = useRef(0);
  const timerRef = useRef(null);
  const [secondsLeft, setSecondsLeft] = useState(MAX_CLIP_MS / 1000);

  const seenIds = useRef(new Set());
  const liveRef = useRef(false); // true once we've had a server (non-cache) snapshot

  const changeMode = (m) => {
    modeRef.current = m;
    setMode(m);
  };

  // Ask for the mic up front, so the permission dialog doesn't pop up in the
  // middle of the user's first press-and-hold (which swallows the release).
  useEffect(() => {
    (async () => {
      let ok = await hasMicPermission();
      if (!ok) ok = await requestMicPermission();
      setMicGranted(ok);
    })();
  }, []);

  useEffect(() => {
    setPlaybackListener((clip) => setNowPlaying(clip ? clip.senderName || "Someone" : null));

    const unsubscribe = listenToClips(
      channel.id,
      (newClips, { fromCache }) => {
        setClips(newClips);
        setListenError(null);
        newClips.forEach((clip) => {
          if (seenIds.current.has(clip.id)) return;
          seenIds.current.add(clip.id);
          const sentMs = clip.sentAt?.toMillis ? clip.sentAt.toMillis() : Date.now();
          const fresh = Date.now() - sentMs < AUTOPLAY_MAX_AGE_MS;
          // The first live snapshot is the existing history — mark it seen
          // but don't play it. Only clips that arrive after that auto-play.
          if (liveRef.current && fresh && clip.senderId !== deviceId && !clip.pending) {
            enqueueClip(clip);
          }
        });
        if (!fromCache) liveRef.current = true;
      },
      (err) => setListenError(friendlyFirebaseError(err))
    );

    return () => {
      unsubscribe();
      setPlaybackListener(null);
      clearPlaybackQueue();
      if (timerRef.current) clearInterval(timerRef.current);
      if (modeRef.current === "recording" || modeRef.current === "starting") cancelRecording();
    };
  }, [channel.id, deviceId]);

  const finishAndSend = useCallback(async () => {
    if (modeRef.current !== "recording") return;
    if (timerRef.current) {
      clearInterval(timerRef.current);
      timerRef.current = null;
    }
    changeMode("sending");
    try {
      const { audio, durationMs } = await stopRecording();
      if (!audio) {
        setHint("Too short — hold the button while you talk.");
        return;
      }
      await withTimeout(
        sendClip({ channelId: channel.id, senderId: deviceId, senderName: userName, audio, mimeType: CLIP_MIME_TYPE, durationMs }),
        20000,
        "Sending is taking too long — it will go out automatically when the connection recovers."
      );
      setHint(null);
    } catch (e) {
      Alert.alert("Send failed", friendlyFirebaseError(e));
    } finally {
      changeMode("idle");
    }
  }, [channel.id, deviceId, userName]);

  const handlePressIn = async () => {
    pressedRef.current = true;
    if (modeRef.current !== "idle") return;

    if (!micGranted) {
      const ok = await requestMicPermission();
      setMicGranted(ok);
      if (!ok) Alert.alert("Microphone permission needed", "Allow microphone access in Android Settings → Apps → PocketPTT → Permissions.");
      else setHint("Microphone ready — press and hold to talk.");
      return;
    }

    changeMode("starting");
    setHint(null);
    try {
      await startRecording();
    } catch (e) {
      changeMode("idle");
      Alert.alert("Couldn't start recording", e?.message || String(e));
      return;
    }

    if (!pressedRef.current) {
      // Released before the recorder was ready — treat as an accidental tap.
      await cancelRecording();
      changeMode("idle");
      setHint("Hold the button down while you talk.");
      return;
    }

    startedAtRef.current = Date.now();
    setSecondsLeft(MAX_CLIP_MS / 1000);
    changeMode("recording");
    timerRef.current = setInterval(() => {
      const elapsed = Date.now() - startedAtRef.current;
      setSecondsLeft(Math.max(0, Math.ceil((MAX_CLIP_MS - elapsed) / 1000)));
      if (elapsed >= MAX_CLIP_MS - 500) finishAndSend(); // hard cap per clip
    }, 250);
  };

  const handlePressOut = () => {
    pressedRef.current = false;
    if (modeRef.current === "recording") finishAndSend();
    // If still "starting", handlePressIn notices pressedRef=false and cancels.
  };

  const shareCode = () => {
    Share.share({
      message: `Join my PocketPTT channel "${channel.name}" with invite code: ${channel.inviteCode}`,
    }).catch(() => {});
  };

  let status = "Ready";
  if (listenError) status = listenError;
  else if (mode === "recording") status = "● Recording…";
  else if (mode === "sending") status = "Sending…";
  else if (nowPlaying) status = `🔊 ${nowPlaying} is talking`;
  else if (hint) status = hint;
  else if (micGranted === false) status = "Microphone permission is off — tap the button to allow it.";

  return (
    <View style={styles.container}>
      <Pressable style={styles.codeBar} onPress={shareCode}>
        <Text style={styles.codeLabel}>Invite code</Text>
        <Text style={styles.codeValue}>{channel.inviteCode}</Text>
        <Text style={styles.codeShare}>Share</Text>
      </Pressable>

      <FlatList
        style={styles.list}
        data={clips}
        keyExtractor={(item) => item.id}
        ListEmptyComponent={<Text style={styles.empty}>No messages yet. Hold the button below to talk.</Text>}
        renderItem={({ item }) => {
          const mine = item.senderId === deviceId;
          return (
            <Pressable
              style={styles.clipRow}
              onPress={() => (item.audio ? enqueueClip({ ...item, id: `${item.id}-replay-${Date.now()}` }) : null)}
            >
              <Text style={styles.clipSender}>
                {mine ? "You" : item.senderName}
                {item.pending ? "  (sending…)" : ""}
              </Text>
              <Text style={styles.clipMeta}>
                {formatTime(item.sentAt)}  ·  {((item.durationMs || 0) / 1000).toFixed(1)}s  {item.audio ? "▶" : ""}
              </Text>
            </Pressable>
          );
        }}
      />

      <Text style={[styles.status, listenError && styles.statusError]}>{status}</Text>

      <View style={styles.pttWrap}>
        <PTTButton
          onPressIn={handlePressIn}
          onPressOut={handlePressOut}
          mode={mode}
          secondsLeft={secondsLeft}
          disabled={mode === "sending"}
        />
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1, backgroundColor: "#fafafa" },
  codeBar: {
    flexDirection: "row",
    alignItems: "center",
    padding: 12,
    backgroundColor: "#e8f1ee",
    borderBottomWidth: 1,
    borderBottomColor: "#d3e3dd",
  },
  codeLabel: { color: "#555", fontSize: 13 },
  codeValue: { flex: 1, fontSize: 18, fontWeight: "700", letterSpacing: 3, marginLeft: 10, color: "#1c1c1c" },
  codeShare: { color: "#2e6e5e", fontWeight: "700" },
  list: { flex: 1, paddingHorizontal: 16 },
  empty: { color: "#888", textAlign: "center", paddingVertical: 30 },
  clipRow: {
    flexDirection: "row",
    justifyContent: "space-between",
    paddingVertical: 12,
    borderBottomWidth: 1,
    borderBottomColor: "#eee",
  },
  clipSender: { fontWeight: "600", color: "#1c1c1c" },
  clipMeta: { color: "#888" },
  status: { textAlign: "center", color: "#555", paddingHorizontal: 16, paddingTop: 10, minHeight: 34 },
  statusError: { color: "#c0392b" },
  pttWrap: { alignItems: "center", paddingVertical: 24 },
});

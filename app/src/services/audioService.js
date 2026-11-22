import { Audio } from "expo-av";
import * as FileSystem from "expo-file-system";

// Voice-optimised recording: 16 kHz mono AAC at 24 kbps (~3 KB/s). The old
// HIGH_QUALITY preset (44.1 kHz stereo, 128 kbps) made clips ~5x larger for
// no audible benefit on speech, and too big to fit in a Firestore document.
const VOICE_RECORDING_OPTIONS = {
  isMeteringEnabled: false,
  android: {
    extension: ".m4a",
    outputFormat: Audio.AndroidOutputFormat.MPEG_4,
    audioEncoder: Audio.AndroidAudioEncoder.AAC,
    sampleRate: 16000,
    numberOfChannels: 1,
    bitRate: 24000,
  },
  ios: {
    extension: ".m4a",
    outputFormat: Audio.IOSOutputFormat.MPEG4AAC,
    audioQuality: Audio.IOSAudioQuality.MEDIUM,
    sampleRate: 16000,
    numberOfChannels: 1,
    bitRate: 24000,
    linearPCMBitDepth: 16,
    linearPCMIsBigEndian: false,
    linearPCMIsFloat: false,
  },
  web: { mimeType: "audio/webm", bitsPerSecond: 24000 },
};

export const MAX_CLIP_MS = 60000;
export const MIN_CLIP_MS = 400;
export const CLIP_MIME_TYPE = "audio/mp4";

let recording = null;

export async function hasMicPermission() {
  const { status } = await Audio.getPermissionsAsync();
  return status === "granted";
}

export async function requestMicPermission() {
  const { status } = await Audio.requestPermissionsAsync();
  return status === "granted";
}

async function setPlaybackMode() {
  await Audio.setAudioModeAsync({
    allowsRecordingIOS: false,
    playsInSilentModeIOS: true,
    shouldDuckAndroid: true,
    playThroughEarpieceAndroid: false,
    staysActiveInBackground: false,
  });
}

export async function startRecording() {
  if (recording) {
    // A previous Recording object that was never unloaded makes
    // prepareToRecordAsync throw "Only one Recording object can be prepared".
    try {
      await recording.stopAndUnloadAsync();
    } catch (e) {}
    recording = null;
  }
  await stopPlayback();
  await Audio.setAudioModeAsync({
    allowsRecordingIOS: true,
    playsInSilentModeIOS: true,
    shouldDuckAndroid: true,
    playThroughEarpieceAndroid: false,
    staysActiveInBackground: false,
  });
  const rec = new Audio.Recording();
  recording = rec;
  try {
    await rec.prepareToRecordAsync(VOICE_RECORDING_OPTIONS);
    await rec.startAsync();
  } catch (e) {
    recording = null;
    try {
      await rec.stopAndUnloadAsync();
    } catch (ignored) {}
    drain();
    throw e;
  }
}

// Stops the recording and returns { audio (base64 or null if too short), durationMs }.
export async function stopRecording() {
  const rec = recording;
  if (!rec) throw new Error("No active recording");
  recording = null;

  let durationMs = 0;
  try {
    const status = await rec.stopAndUnloadAsync();
    durationMs = status?.durationMillis ?? 0;
  } catch (e) {
    // Android throws if stop() is called within ~0.5s of start() because no
    // audio frames were written yet — treat it as an accidental tap.
    await setPlaybackMode().catch(() => {});
    drain();
    return { audio: null, durationMs: 0 };
  }
  const uri = rec.getURI();
  await setPlaybackMode().catch(() => {});

  let audio = null;
  try {
    if (uri && durationMs >= MIN_CLIP_MS) {
      audio = await FileSystem.readAsStringAsync(uri, { encoding: FileSystem.EncodingType.Base64 });
    }
  } finally {
    if (uri) FileSystem.deleteAsync(uri, { idempotent: true }).catch(() => {});
    drain();
  }
  return { audio, durationMs };
}

export async function cancelRecording() {
  const rec = recording;
  recording = null;
  if (rec) {
    try {
      await rec.stopAndUnloadAsync();
    } catch (e) {}
    const uri = rec.getURI();
    if (uri) FileSystem.deleteAsync(uri, { idempotent: true }).catch(() => {});
  }
  await setPlaybackMode().catch(() => {});
  drain();
}

// --- Playback queue -----------------------------------------------------
// Incoming clips are played one at a time, in order, and never while you are
// talking (they wait until you release the button).

const queue = [];
let current = null; // { sound, clip, finish }
let draining = false;
let listener = null;

// fn(clip | null) is called when a clip starts playing / playback goes idle.
export function setPlaybackListener(fn) {
  listener = fn;
}

function notify(clip) {
  if (listener) listener(clip);
}

export function enqueueClip(clip) {
  if (!clip?.audio) return;
  queue.push(clip);
  drain();
}

async function playOne(clip) {
  const file = `${FileSystem.cacheDirectory}clip-${clip.id}.m4a`;
  await FileSystem.writeAsStringAsync(file, clip.audio, { encoding: FileSystem.EncodingType.Base64 });
  let sound = null;
  try {
    await setPlaybackMode();
    ({ sound } = await Audio.Sound.createAsync({ uri: file }, { shouldPlay: false }));
    notify(clip);
    await new Promise((resolve) => {
      // Safety net in case the player never reports "finished".
      const guard = setTimeout(resolve, (clip.durationMs || MAX_CLIP_MS) + 5000);
      const finish = () => {
        clearTimeout(guard);
        resolve();
      };
      current = { sound, clip, finish };
      sound.setOnPlaybackStatusUpdate((s) => {
        if (s.didJustFinish || (!s.isLoaded && s.error)) finish();
      });
      sound.playAsync().catch(finish);
    });
  } finally {
    current = null;
    if (sound) await sound.unloadAsync().catch(() => {});
    notify(null);
    FileSystem.deleteAsync(file, { idempotent: true }).catch(() => {});
  }
}

async function drain() {
  if (draining) return;
  draining = true;
  try {
    while (queue.length > 0 && !recording) {
      const clip = queue.shift();
      try {
        await playOne(clip);
      } catch (e) {
        console.warn("Playback failed", e);
      }
    }
  } finally {
    draining = false;
  }
}

export async function stopPlayback() {
  const c = current;
  if (c) {
    try {
      await c.sound.stopAsync();
    } catch (e) {}
    c.finish();
  }
}

export async function clearPlaybackQueue() {
  queue.length = 0;
  await stopPlayback();
}

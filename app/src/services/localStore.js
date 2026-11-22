import * as FileSystem from "expo-file-system";

// Tiny JSON persistence on top of expo-file-system (already a dependency), so
// the display name, device id and joined channels survive an app restart
// without adding a new native module.

const FILE = `${FileSystem.documentDirectory}pocketptt-state.json`;

function randomId() {
  const chars = "abcdefghijklmnopqrstuvwxyz0123456789";
  let id = "";
  for (let i = 0; i < 20; i++) id += chars[Math.floor(Math.random() * chars.length)];
  return id;
}

export async function loadState() {
  let state = {};
  try {
    const info = await FileSystem.getInfoAsync(FILE);
    if (info.exists) {
      state = JSON.parse(await FileSystem.readAsStringAsync(FILE)) || {};
    }
  } catch (e) {
    // Corrupt or unreadable file — start fresh rather than crash on launch.
    state = {};
  }
  const result = {
    // A stable per-install id. Display names can collide ("Me", "Dad"), so
    // "is this clip mine?" and member doc ids use this instead of the name.
    deviceId: typeof state.deviceId === "string" && state.deviceId ? state.deviceId : randomId(),
    userName: typeof state.userName === "string" ? state.userName : "",
    channels: Array.isArray(state.channels) ? state.channels : [],
  };
  if (!state.deviceId) await saveState(result);
  return result;
}

export async function saveState(state) {
  try {
    await FileSystem.writeAsStringAsync(FILE, JSON.stringify(state));
  } catch (e) {
    console.warn("Could not save app state", e);
  }
}

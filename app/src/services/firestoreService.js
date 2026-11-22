import {
  collection,
  addDoc,
  doc,
  getDoc,
  query,
  orderBy,
  onSnapshot,
  serverTimestamp,
  limit,
  writeBatch,
} from "firebase/firestore";
import { db } from "../firebaseConfig";
import { INVITE_CODE_ALPHABET, INVITE_CODE_LENGTH } from "../utils/validation";

// --- Channels -----------------------------------------------------------
// A channel is a closed group: created with a name, joined only via an
// explicit invite code.

function generateInviteCode() {
  let code = "";
  for (let i = 0; i < INVITE_CODE_LENGTH; i++) {
    code += INVITE_CODE_ALPHABET[Math.floor(Math.random() * INVITE_CODE_ALPHABET.length)];
  }
  return code;
}

// Picks a code that isn't already taken. The rules forbid overwriting an
// existing channelsByCode doc, so a collision would otherwise surface as a
// confusing "permission denied".
async function pickFreeInviteCode() {
  for (let attempt = 0; attempt < 5; attempt++) {
    const code = generateInviteCode();
    const snap = await getDoc(doc(db, "channelsByCode", code));
    if (!snap.exists()) return code;
  }
  throw new Error("Couldn't generate a unique invite code — please try again.");
}

export async function createChannel(name, { deviceId, userName }) {
  const inviteCode = await pickFreeInviteCode();
  const channelRef = doc(collection(db, "channels"));

  // One atomic batch: either the channel, its owner membership and the code
  // lookup all exist, or none of them do (no half-created channels).
  const batch = writeBatch(db);
  batch.set(channelRef, {
    name,
    inviteCode,
    ownerName: userName,
    ownerId: deviceId,
    createdAt: serverTimestamp(),
  });
  batch.set(doc(db, "channels", channelRef.id, "members", deviceId), {
    name: userName,
    joinedAt: serverTimestamp(),
  });
  batch.set(doc(db, "channelsByCode", inviteCode), { channelId: channelRef.id });
  await batch.commit();

  return { id: channelRef.id, name, inviteCode };
}

export async function joinChannelByCode(inviteCode, { deviceId, userName }) {
  const codeSnap = await getDoc(doc(db, "channelsByCode", inviteCode));
  if (!codeSnap.exists()) {
    const err = new Error("No channel uses that invite code. Check the code and try again.");
    err.code = "app/code-not-found";
    throw err;
  }
  const channelId = codeSnap.data().channelId;
  const channelSnap = await getDoc(doc(db, "channels", channelId));
  const name = channelSnap.exists() ? channelSnap.data().name : inviteCode;

  const batch = writeBatch(db);
  batch.set(doc(db, "channels", channelId, "members", deviceId), {
    name: userName,
    joinedAt: serverTimestamp(),
  });
  await batch.commit();

  return { id: channelId, name, inviteCode };
}

// --- Voice clips ("transmissions") --------------------------------------
// The audio itself (base64 AAC) lives in the clip document. A 60 s clip at
// 24 kbps is ~240 KB of base64, comfortably under Firestore's 1 MiB doc limit.

export async function sendClip({ channelId, senderId, senderName, audio, mimeType, durationMs }) {
  await addDoc(collection(db, "channels", channelId, "clips"), {
    senderId,
    senderName,
    audio,
    mimeType,
    durationMs: Math.round(durationMs),
    sentAt: serverTimestamp(),
  });
}

// Live-listens for the most recent clips in a channel, oldest first.
export function listenToClips(channelId, onClips, onError) {
  const q = query(collection(db, "channels", channelId, "clips"), orderBy("sentAt", "desc"), limit(20));
  return onSnapshot(
    q,
    (snapshot) => {
      const clips = snapshot.docs.map((d) => ({
        id: d.id,
        ...d.data({ serverTimestamps: "estimate" }),
        pending: d.metadata.hasPendingWrites,
      }));
      onClips(clips.reverse(), { fromCache: snapshot.metadata.fromCache });
    },
    (err) => onError && onError(err)
  );
}

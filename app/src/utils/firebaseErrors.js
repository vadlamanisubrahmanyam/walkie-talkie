import { isFirebaseConfigured } from "../firebaseConfig";

// Turns a raw Firebase/JS error into a message that says exactly what to fix.
// The two most common first-run failures are (1) the Firestore database was
// never created and (2) the security rules in firestore.rules were never
// published — both happen in the Firebase console, not in the app.
export function friendlyFirebaseError(e) {
  if (!isFirebaseConfigured()) {
    return "Firebase isn't set up yet — add your project keys to src/firebaseConfig.js.";
  }
  const code = e?.code || "";
  const msg = e?.message || "";

  if (code === "permission-denied" || /insufficient permissions/i.test(msg)) {
    return "Firestore rules are blocking the app. In Firebase Console → Firestore Database → Rules, paste app/firestore.rules and click Publish.";
  }
  if (code === "not-found" || /does not exist|NOT_FOUND/i.test(msg)) {
    return "No Firestore database found. In Firebase Console → Build → Firestore Database, click Create database.";
  }
  if (code === "failed-precondition" && /index/i.test(msg)) {
    return "Firestore needs an index for this query — open the link in the device log to create it.";
  }
  if (code === "resource-exhausted") {
    return "Firebase free-tier daily quota reached. Try again tomorrow.";
  }
  if (code === "unavailable" || /offline|network/i.test(msg)) {
    return "No connection to Firebase — check WiFi/mobile data and try again.";
  }
  if (code === "invalid-argument" && /longer than|exceeds/i.test(msg)) {
    return "That message is too long to send. Keep it under 60 seconds.";
  }
  return msg || "Something went wrong. Please try again.";
}

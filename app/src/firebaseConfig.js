// Firebase web config from Firebase console → Project settings → Your apps → Web app.
// This is safe to commit (Firebase web config is not a secret) as long as your
// Firestore security rules actually enforce access control (see firestore.rules).
//
// v0.2: Firebase *Storage* is no longer used. Voice clips are small (16 kHz mono
// AAC, ~3 KB per second) and are stored directly inside the Firestore clip
// document. Storage buckets on new projects require the paid Blaze plan, so
// dropping it means the whole app runs on the free Spark plan.

import { initializeApp } from "firebase/app";
import { initializeFirestore } from "firebase/firestore";

const firebaseConfig = {
  apiKey: "AIzaSyC7YnH27cYfIu-09uwcVgxC_P4oqhUe7hg",
  authDomain: "walkie-talkie-6f866.firebaseapp.com",
  databaseURL: "https://walkie-talkie-6f866-default-rtdb.asia-southeast1.firebasedatabase.app",
  projectId: "walkie-talkie-6f866",
  storageBucket: "walkie-talkie-6f866.firebasestorage.app",
  messagingSenderId: "1007349613163",
  appId: "1:1007349613163:web:a60f73928a39fa103f272e",
  measurementId: "G-P8G8E6MCXT",
};

export function isFirebaseConfigured() {
  return Object.values(firebaseConfig).every((v) => !String(v).includes("REPLACE_ME"));
}

export const app = initializeApp(firebaseConfig);

// Firestore's default WebChannel streaming transport is unreliable in React
// Native (reads/writes can hang with no error). Long-polling is the supported
// transport for RN.
export const db = initializeFirestore(app, {
  experimentalForceLongPolling: true,
  useFetchStreams: false,
});

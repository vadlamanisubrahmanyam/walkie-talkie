# PocketPTT — Internet-based Walkie-Talkie (Android)

Push-to-talk voice messaging over Firebase (Option A from the design doc:
store-and-forward voice clips, not live streaming). No cellular voice, no
paid relay infra — works over WiFi or mobile data.

Follows the same build pattern as FamilyCircle / SpamGuard / CallVault:

```
Expo managed workflow → expo prebuild → Gradle → GitHub Actions → signed APK → sideload via ADB
```

No local Android SDK/Studio required. No EAS, no Play Store.

## Repo layout

```
.github/workflows/build-android.yml   CI: builds a signed release APK
app/                                   all Expo/React Native source
  App.js                               navigation shell
  src/screens/                         Channels, Channel (PTT), Settings
  src/services/                        audioService.js, firestoreService.js
  src/firebaseConfig.js                Firebase project keys
  firestore.rules                      security rules — MUST be published
  firebase.json, .firebaserc           lets `firebase deploy --only firestore:rules` work
```

## First-time setup (do these BEFORE testing — the app cannot work without them)

Everything runs on the **free Spark plan**. Firebase Storage is no longer used
(v0.2 stores voice clips inside Firestore), so no Blaze/billing upgrade is needed.

1. **Create the Firestore database** — Firebase Console → project
   `walkie-talkie-6f866` → Build → **Firestore Database** → *Create database*
   → pick a location (e.g. `asia-south1`) → start in **production mode**.
   If this step is skipped, Create/Join fail with "database does not exist"
   or hang until the 20-second timeout.
2. **Publish the security rules** — Firestore Database → **Rules** tab → replace
   everything with the contents of `app/firestore.rules` → **Publish**.
   If skipped, Create/Join fail with "Missing or insufficient permissions".
   (Or from the `app/` folder: `npx firebase-tools login` then
   `npx firebase-tools deploy --only firestore:rules`.)
3. Push to GitHub — the Actions workflow builds `app-release.apk` as an artifact.
4. Uninstall the old PocketPTT from the phone first (the stored state format
   changed), then `adb install app-release.apk`.
5. On each phone, enter a display name. On phone A, create a channel and share the
   invite code; on phone B, join with that code. Hold the button to talk.

Supported: Android 6.0+ (minSdk 23) — includes Nokia 8 (Android 9) and Samsung
tablets. Any two devices on any network (WiFi on one, mobile data on the other)
work, because all traffic relays through Firebase.

## Before your first real CI build

`expo prebuild --clean` regenerates `android/` from scratch every run, so the
release **signing config** needs to be wired in via a config plugin (or a
small patch step in the workflow) pointing `android/app/build.gradle` at
`release.keystore` — the same pattern used in CallVault for a fixed,
committed signing identity. Add `ANDROID_KEYSTORE_BASE64` (and the
matching store/key passwords) as GitHub Actions secrets once you've
generated a keystore.

## Known v1 limitations (see design doc for detail)

- No offline / no-internet mode yet (WiFi-Direct is phase 2).
- No push notification when app is backgrounded — only reacts while the
  Channel screen is open. Background delivery via FCM is a near-term next step.
- Android only.

# PocketPTT — walkie-talkie without a SIM (Android)

Push-to-talk voice between phones that have PocketPTT installed. No SIM or phone
number needed. Two ways to connect, and you can switch on both:

| Mode | Works over | Range | Needs |
|---|---|---|---|
| **Internet** | Wi-Fi or mobile data, any network on either side | Anywhere | Internet on each phone |
| **Nearby** | Bluetooth / BLE / Wi-Fi Direct, picked automatically | ~30–100 m (more with relays) | Nothing: no internet, router or SIM |

- **Live:** your voice is streamed in 250 ms blocks while you hold the button, so the others hear you about half a second later. It's not a recorded clip sent after you let go.
- **Always on standby:** while a channel is on, a notification keeps the radio listening with the screen off or other apps open. Tap **Turn off** in the notification or in the app to stop.
- **Bridge:** a phone with both modes on forwards between them. Someone out of internet coverage can talk to the internet channel through a nearby phone that has data.
- **Mesh:** in Nearby mode, blocks are relayed up to 3 hops, so a phone in the middle extends the range.
- **Half duplex:** like a real radio, one person talks at a time. If two people talk at once, you hear them one after the other.
- **Recent list:** the last 10 received messages can be replayed with ▶.
- **Tap-to-talk:** optional hands-free mode. Tap once to start, tap again to send.

## Using it

1. Install the APK on every phone and enter a name.
2. One person taps **New channel**. The app makes a 6-letter code. Tap **Share** to send it.
3. Everyone else taps **Join with code** and types it.
4. On the channel screen, choose **Internet**, **Nearby**, or both. Hold the big button to talk and release to send.

For offline use, the phones only need the same channel code. Join it once while online, or type the code with no internet and the app joins it for Nearby use. Nearby mode asks for the *Nearby devices* permission (Android 12+) or *Location* (Android 8–11). Keep Bluetooth and Wi-Fi switched on. Wi-Fi doesn't need to be connected to any network.

## Getting the APK

1. Commit and push this folder with GitHub Desktop (repo `walkie-talkie`, branch `main`).
2. On GitHub, open **Actions → Build signed APK**, open the latest green run, and download **pocket-ptt-release-apk** under *Artifacts*.
3. Unzip it and install `PocketPTT-2.0.<n>.apk` on each phone.

**Upgrading from the old Expo PocketPTT (v0.x):** uninstall it first. The new app has a different package id (`com.subbu.pocketptt`) and signing key, so both would otherwise sit side by side.

## Firebase (internet mode) — one-time step

Internet mode uses the **Realtime Database** of Firebase project `walkie-talkie-6f866` via its REST API. There's no Firebase SDK and no `google-services.json`, and it stays on the free Spark plan. Firestore and Storage are no longer used.

The database was created in *test mode*. Test-mode rules **expire after 30 days**, and after that every phone shows "Firebase refused access". To stop that, publish the permanent rules once:

- Firebase console → **Realtime Database → Rules** → paste the contents of [`database.rules.json`](database.rules.json) → **Publish**,
- or from this folder: `npx firebase-tools login` then `npx firebase-tools deploy --only database`.

Old transmissions are deleted automatically after 10 minutes, so usage stays far below the free quota. Audio is about 8 KB/s while someone talks.

## Project layout

```
app/src/main/java/com/subbu/pocketptt/
  MainActivity.kt         Compose entry point
  ui/Screens.kt           name, channel list, channel (PTT) screens
  Radio.kt                the engine: mic, speaker, both links, bridging
  PttService.kt           foreground service that keeps it on the air
  audio/                  Recorder (16 kHz), Player (jitter buffer, one talker at a time), IMA-ADPCM codec
  net/InternetLink.kt     Firebase RTDB REST + Server-Sent Events
  net/NearbyLink.kt       Google Nearby Connections (P2P_CLUSTER mesh)
app/release.keystore      committed self-signed signing key (see scripts/make_keystore.py)
database.rules.json       Realtime Database rules to publish
```

Android 8.0+ (minSdk 26). Nearby mode needs Google Play services, which ordinary Android phones have.
Built by GitHub Actions. No local Android Studio or SDK needed.

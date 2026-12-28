<h1 align="center">Dalang</h1>

<p align="center">
  Your phone as the remote for an Android TV box.<br>
  No infrared. Nothing to install on the phone. Works in every app.
</p>

<p align="center">
  <img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue">
  <img alt="Android 6.0+" src="https://img.shields.io/badge/android-6.0%2B-3DDC84">
  <img alt="Requires root" src="https://img.shields.io/badge/requires-root-red">
</p>

---

Dalang runs on the TV box and serves a small remote page over your Wi-Fi. Scan a QR code, and your phone's browser becomes a D-pad, volume control and keyboard. Keys are injected at the kernel input layer, so the TV reacts exactly as it does to the original remote: in the launcher, YouTube, VLC, settings, anywhere.

> *Dalang* is the puppeteer in Javanese wayang. The phone pulls the strings; the TV moves.

```
Phone browser ──── Wi-Fi ────▶ Dalang (on the TV box) ──── root ────▶ /dev/input ────▶ any app
```

## Features

- **Nothing on the phone.** A QR code and a web page. No app, no account.
- **Every app, not just one.** Real key events, same as the physical remote.
- **Full remote.** D-pad, OK (tap or hold), Back, Home, Play/Pause, volume, mute, sleep.
- **Type from the phone.** A text box for search fields, with Delete and Search keys.
- **Fast.** A persistent root shell keeps key presses under 100 ms.
- **Safe pairing.** Rotating PIN, per-phone tokens, brute-force lockout. [Details below.](#security)
- **Starts at boot.** Ready after a power cut.

## Requirements

- An Android TV box with **root** (`su`, for example SuperSU or Magisk). Android does not let normal apps inject keys into other apps, so root is not optional.
- Android 6.0 or later.
- Phone and box on the same Wi-Fi.

## Quick start

**1. Install on the box**

```bash
./gradlew assembleDebug          # Windows: gradlew.bat assembleDebug
adb connect <box-ip>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**2. Open Dalang on the TV** and allow the root request. Choose to remember it.

**3. Pair the phone.** The TV shows a QR code, an address and a 6-digit PIN. Scan the QR code with the phone camera. Next time, just open the saved address.

> Tip: reserve the box's IP in your router so the bookmark never breaks.

## Controls

| Phone | TV |
|---|---|
| Arrows, **OK** | Navigate and select. Hold OK for a long press. |
| Back, Home | Back, launcher |
| Play/Pause | Media play/pause |
| Volume, Mute | System volume |
| Power icon | Sleep |
| Text box + Send | Type letters, digits and spaces |

Hold the arrow, volume or delete keys to repeat.

## Security

Dalang runs a root-capable service on your network, so it is strict by default.

- **Pair only on demand.** A phone can pair only while the Dalang screen is open on the TV. The PIN changes every 2 minutes and after each pairing.
- **Per-phone tokens.** Random 192-bit tokens, up to 8 phones. *Forget all phones* revokes everything.
- **Lockout.** Five wrong PINs lock that device out for 60 seconds. Others are not affected.
- **No shell injection.** The phone sends key *names*. A fixed table turns them into key codes.
- **Hardened server.** 5-second request deadline, header limits and a bounded worker pool.
- **Local only.** No cloud, no account, no telemetry.

**Trade-off:** traffic is plain HTTP on your LAN. Use it on a network you trust, not public Wi-Fi.

## Compatibility

| Setup | Status |
|---|---|
| Xiaomi Mi Box 3, Android 6.0.1, SuperSU | Tested end to end |
| Other Amlogic boxes with the same remote layout | Likely, untested |
| Other boxes, newer Android, Magisk | Untested, may need key codes adjusted |
| Phone browsers | Tested on one Android phone |

If your box uses a different input device or key layout, find it with `getevent -lp` and `/system/usr/keylayout/*.kl`, then adjust the constants in [`RemoteInput.kt`](app/src/main/java/app/remotetv/RemoteInput.kt).

**Not supported:** waking a sleeping TV from the phone, and non-Latin text.

## How it works

1. `RemoteService` runs a foreground HTTP server on the first free port in 8080–8090.
2. `GET /` serves one static page. It sends commands with `fetch` and an `X-Token` header.
3. `RemoteInput` keeps one persistent `su` shell and writes raw `input_event` structures to the box's keypad device. A long press is key-down, a 1.1 s hold with kernel auto-repeat, then key-up.
4. Home opens the launcher with an intent. Sleep uses the system sleep key.

<details>
<summary>HTTP API</summary>

| Request | Auth | Purpose |
|---|---|---|
| `GET /` | none | Remote page |
| `POST /pair` | `X-Pin`, only while the TV screen is open | Exchange PIN for a token |
| `POST /key/<name>` | `X-Token` | Press a key |
| `POST /text` | `X-Token` | Type text (max 200 chars) |
| `POST /ping` | `X-Token` | Check the token |

Key names: `up` `down` `left` `right` `ok` `ok_hold` `back` `enter` `del` `playpause` `sys_volup` `sys_voldown` `sys_mute` `sys_home` `sys_sleep`

</details>

## Build

JDK 17+ and the Android SDK. On Windows, Android Studio's bundled JBR works as `JAVA_HOME`.

```bash
./gradlew assembleDebug
```

Debug builds use the standard Android debug key. Reinstalling resets the root grant on some firmware, so expect to approve the prompt again.

## Contributing

Issues and pull requests are welcome. For compatibility reports, include your box model, Android version, root method and the output of `getevent -lp`.

## License

[MIT](LICENSE). Uses [ZXing](https://github.com/zxing/zxing) (Apache-2.0) to draw the QR code.

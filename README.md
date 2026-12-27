# Remote HP

> Turn any phone into a remote control for an Android TV box. No infrared, and nothing to install on the phone.

Remote HP runs on the TV box and serves a small web remote to any phone on the same Wi-Fi. It injects real key events at the system input layer, so it controls **any** app on the box: the launcher, YouTube, Spotify, VLC, settings, anything the physical remote can control.

**Tested on:** Xiaomi Mi Box 3 (Android 6.0.1, API 23, rooted). See [Compatibility](#compatibility-and-testing-status) for what that means for other devices.

---

Turns a phone into a remote control for an Android TV box over the local network.

```
 Phone browser  ──HTTP over Wi-Fi──▶  Remote HP (on the TV box)  ──root──▶  /dev/input  ──▶  any TV app
```

The phone needs nothing but a web browser. The TV box runs a tiny HTTP server and injects real key events at the kernel input layer, so the keys behave exactly like presses on the original remote, in every app.

### Highlights

- **Nothing to install on the phone.** Scan a QR code and use the page in your browser.
- **Works everywhere on the box.** Home screen, YouTube, Spotify, VLC, settings: anything the physical remote can control.
- **Complete remote.** D-pad, OK, Back, Play/Pause, TV Home, volume up and down, mute, sleep, plus a text box for typing into search fields.
- **Long press on OK.** Hold OK on the phone to get the same long-press behaviour as the physical key (for example YouTube's context menu).
- **Single-screen layout.** The phone page fits one screen with no scrolling, and uses SVG icons so nothing renders as a broken glyph.
- **Safe pairing.** Rotating PIN, QR code and per-phone tokens (see [Security](#security)).
- **Starts at boot.** A boot receiver starts the service automatically, so the remote is ready after a power cut.

### Requirements

- An Android TV box or set-top box with **root access** (the `su` binary, for example SuperSU or Magisk).
- Android 6.0 or later (`minSdk 23`).
- The box and the phone on the **same Wi-Fi/LAN**.
- For installing: a computer with `adb`, and JDK 17+ to build from source.

> **Root is mandatory.** Android does not let an ordinary app inject key events into other apps. Remote HP asks the root shell to write input events directly. Without root, it cannot work.

### Install

1. Build the APK:
   ```bash
   ./gradlew assembleDebug        # Windows: gradlew.bat assembleDebug
   ```
   Output: `app/build/outputs/apk/debug/app-debug.apk`
2. Enable developer options and network ADB on the box, then sideload:
   ```bash
   adb connect <box-ip>:5555
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
3. Open **Remote HP** on the TV (it appears in the Leanback launcher).
4. Your root manager shows a superuser request. **Allow it and choose to remember the choice.** Do this once.

> Reinstalling the APK resets the root grant on some firmware, so expect to approve the prompt again after updating.

### First-time pairing

1. Keep the Remote HP screen open on the TV. It shows a **QR code**, the address and a **6-digit PIN**.
2. On the phone, scan the QR code with the camera and open the link. It pairs automatically.
   Alternatively, type the address shown on the TV into the phone browser and enter the PIN.
3. The page shows **Connected**. The phone is remembered, so next time just open the address; no PIN is needed.

Tip: give the TV box a fixed address in your router (DHCP reservation) so the bookmark on your phone never breaks.

### Daily use

Open the saved address on the phone. Tap a key to press it. Hold the arrow, volume or delete keys to repeat. Hold **OK** for a long press. Type in the text field and press **Send** to type into whatever search box is focused on the TV.

| Phone button | Effect on the TV |
|---|---|
| Arrows, OK | D-pad navigation and select (hold OK for long press) |
| Back | Back |
| Play/Pause | Media play/pause |
| Home | Opens the TV launcher |
| Volume −/+, Mute | System volume |
| Power icon | Puts the TV into sleep |
| Text field + Send | Types letters, digits and spaces |
| Delete, Search (⏎) | Deletes a character, confirms a search |

### How it works

1. **Service.** `RemoteService` is a foreground service that runs `RemoteServer`, a small HTTP server on the first free port in 8080–8090.
2. **Page.** `GET /` returns a single static HTML page from the app's assets. The page holds the phone's token and sends commands with `fetch`.
3. **Commands.** `POST /key/<name>` and `POST /text` are authenticated with the `X-Token` header.
4. **Input.** Key names are mapped by a fixed table to Linux key codes. `RemoteInput` keeps one persistent `su` shell and writes raw `input_event` structures to the box's input device. A persistent shell makes a key press take well under 100 ms; spawning `su` per key took over a second.
5. **Special cases.** TV Home opens the launcher with an intent (some firmware ignores a synthetic Home key). Sleep uses the system sleep key. A long press writes key-down, holds about 1.1 s while the kernel auto-repeats, then key-up.
6. **Pairing.** See below.

#### HTTP API

| Method and path | Auth | Purpose |
|---|---|---|
| `GET /` | none | The remote web page |
| `POST /pair` | `X-Pin`, only while the TV screen is open | Exchange the PIN for a token |
| `POST /key/<name>` | `X-Token` | Press a key (`up`, `down`, `left`, `right`, `ok`, `ok_hold`, `back`, `enter`, `del`, `playpause`, `sys_volup`, `sys_voldown`, `sys_mute`, `sys_home`, `sys_sleep`) |
| `POST /text` | `X-Token` | Type text. Body: `{"text":"..."}` (max 200 characters) |
| `POST /ping` | `X-Token` | Check the token is still valid |

### Security

Remote HP runs a root-capable service on your network, so it is deliberately strict:

- **Pairing is explicit.** A new phone can pair only while the Remote HP screen is open on the TV. The 6-digit PIN rotates every 2 minutes, on screen open, and after every successful pairing, so a PIN works once.
- **Tokens.** A paired phone receives a random 192-bit token. Up to 8 phones can be paired. **Forget all phones** (press twice) revokes everything.
- **Brute-force protection.** Five wrong attempts lock that client address out for 60 seconds. Counting is per address, so one device cannot lock out the others.
- **Hardened server.** Each request must finish within 5 seconds, headers are capped, and a bounded worker pool drops excess connections, so slow or flooding clients cannot tie it up.
- **No shell injection.** Phones send key *names*, never commands. Names map through a fixed table, and typed text is limited to known characters (letters, digits, space).
- **Cross-site safety.** Every command needs a custom header, so a web page you visit cannot make your browser operate the TV.
- **No data leaves your network.** There is no cloud, account or telemetry.

**Known trade-offs:** traffic is plain HTTP on the LAN, so someone able to sniff your Wi-Fi traffic could read a token. Use it on a network you trust, not on public Wi-Fi. A nearby person who is already on your network can also try to pair while the TV screen is open, but must guess the current PIN within 5 tries per minute.

### Optional: faster start after boot

The boot receiver starts the service when Android finishes booting, which on slow boxes can take a minute or more because other apps receive the broadcast first. If you are comfortable editing the system partition, a root boot script can start the service sooner (and enable network ADB). This is device-specific and not part of the app, so it is intentionally not automated here.

---

---

## Compatibility and testing status

Remote HP writes to the input device used by the box's built-in remote and uses the key codes of that device's key-layout file.

| Item | Status |
|---|---|
| Xiaomi Mi Box 3, Android 6.0.1, rooted (SuperSU) | Tested end to end |
| Other Amlogic boxes with the same remote layout | Likely to work, **untested** |
| Other boxes | May need `DEVICE` and the key codes adjusted in `RemoteInput.kt` |
| Newer Android versions and Magisk | **Untested** |
| Phone browsers | Tested on one Android phone; iOS Safari and others **untested** |

If your box uses a different input device or key layout, find yours with `getevent -lp` and `/system/usr/keylayout/*.kl`, then adjust the constants at the top of `app/src/main/java/app/remotetv/RemoteInput.kt`.

Verified on the reference device: arrows, OK and long-press OK, Back, Play/Pause, volume, mute, TV Home, delete, typing, sleep, PIN and QR pairing (including a real phone camera), token revocation, lockout behaviour, boot autostart.

Not covered: waking a sleeping TV from the phone (use the original remote), multiple phones used at the same time, and any non-Latin text input.

## Pros and cons

**Pros**
- No infrared blaster and nothing to install on the phone.
- Controls the whole box, not a single app.
- Real key events, so behaviour matches the physical remote.
- Fast: key presses arrive in tens of milliseconds.
- Small, dependency-light (a single QR library), no cloud, no telemetry.
- Strict pairing and abuse protection for a service that runs as root.

**Cons**
- **Needs root**, which many boxes do not have.
- Device-specific input mapping; other hardware may need code changes.
- Plain HTTP on the LAN; not for untrusted networks.
- The box's address can change unless you reserve it in your router.
- Cannot wake the TV from sleep.
- Text input is limited to letters, digits and space.

---

## Build from source

Requirements: JDK 17+, Android SDK (compileSdk 37), `adb`.

```bash
./gradlew assembleDebug      # output: app/build/outputs/apk/debug/app-debug.apk
```

On Windows use `gradlew.bat` and point `JAVA_HOME` at a JDK 17+ (Android Studio's bundled JBR works). Debug builds are signed with the standard Android debug key, so no setup is needed.

## Repository layout

```
app/src/main/java/app/remotetv/   RemoteServer (HTTP), Pairing (PIN/QR/tokens), RemoteInput (root key injection), service and boot receiver
app/src/main/assets/remote.html   the phone-side web page (single file, no dependencies)
```

## Contributing

Issues and pull requests are welcome. When reporting a compatibility problem, please include your device model, Android version, root method and the output of `getevent -lp`.

## Licence

Released under the [MIT License](LICENSE).

## Credits

- Uses [ZXing](https://github.com/zxing/zxing) (Apache-2.0) to draw the QR code.

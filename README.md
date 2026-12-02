# SovEmu.Android

The Android client for [SovEmu](https://github.com/sovereign-media/SovEmu): sign in to a SovEmu
server, pick a system and a game, and play it streamed over WebRTC with a gamepad or the touch
controller.

Checked out as a submodule of `SovEmu` (unpinned, `branch = main`); it builds on its own.

## Modules

| Module | What |
|---|---|
| `common/core` | Plain Kotlin/JVM: the gameplay contract's wire protocol (`Protocol.kt`: the `input` and `control` channels) and the start of a game (`StartGame.kt`), controller IDs, input names, mappings, hotkeys and players (`Controllers.kt`, after SovEmu's `docs/CONTROLLERS.md`), the GraphQL operations (`src/main/graphql/operations.graphql`, generated into typed Kotlin by Apollo from a copy of the server's `schema.graphql`), the sign-in (`Auth.kt`: the server's `bootstrapConfig` first, then, as its device client, a code to approve elsewhere (`DevicePairing.kt`, the device grant, with its QR code in `Qr.kt`) or the password fallback, and the OAuth refresh-token grant, at the URLs and client id it names, one refresh at a time, the bearer interceptor), and the game-list logic (`GameList.kt`). Its tests read a copy of `SovEmu.Protocol`'s `vectors.json`, as the server's and the other clients' do. |
| `common/data` | The API on Android: Apollo Kotlin over OkHttp (`POST /graphql`) with its sign-in (`SovEmuApi`), the settings and the Keystore-sealed refresh token, the library's state (`Store`), game sessions and client events. |
| `common/stream` | The game's stream: Stream's libwebrtc build (`Stream`, `StreamView`, the low-latency decoder factory) and the controllers (`Controller`, `InputPresence`). The only module with WebRTC. |
| `common/designsystem` | The theme, colours, Lucide icons, focus, and the widgets that know nothing of the server (buttons, chips, filter fields, the side panel, the TV keyboard and text field). |
| `common/feature` | Navigation 3 over a back stack of routes, and Jetpack Compose UI after the web client's (sign-in; home with the featured hero and rows of games to continue, systems and new arrivals; a system's cover grid with sort, filters, A–Z jump and a game panel; the player), Coil for artwork, and `SovEmuActivity`, which every app's `MainActivity` extends. |
| `apps/mobile` | The phone and tablet app (`media.sovereign.sovemu.mobile`): touch, the touch controller, the browser sign-in. Its baseline profile comes from `:baselineprofile-mobile`. |
| `apps/androidtv` | The Android TV and Google TV app (`media.sovereign.sovemu.tv`): the D-pad, the TV keyboard, sign-in with a code. Its baseline profile (`:baselineprofile`) is the Fire TV app's too. |
| `apps/firetv` | The Fire TV app (`media.sovereign.sovemu.firetv`): the Android TV app with a manifest for Fire OS. |

The apps are thin shells over `common/`, as in Sovereign.Android: a module depends only on those
above it in the table, and `build-logic/` holds the convention plugins that configure them.

## Building

Needs JDK 21 and the Android SDK (platform 37). Put the SDK path in `local.properties`
(`sdk.dir=…`), then:

```bash
./gradlew spotlessCheck :common:core:test testDebugUnitTest \
  :apps:mobile:assembleDebug :apps:androidtv:assembleDebug :apps:firetv:assembleDebug   # what CI runs
./gradlew spotlessApply                     # formats every Kotlin and Gradle file (ktlint)
git config core.hooksPath .githooks         # once per clone: the format is checked before a push
```

Iterate on the debug build of the app for the device (`./gradlew :apps:androidtv:installDebug`,
`:apps:firetv:installDebug` or `:apps:mobile:installDebug`, or Run in Android Studio): it skips R8,
and packages WebRTC only for `arm64-v8a` and the `x86_64` emulator; add `-Pabi=armeabi-v7a` for a
32-bit device such as a Fire TV Stick, or `-Pabi=all`. Gradle's build cache is on, so a clean
build, a branch switch or a new worktree reuses what an earlier build compiled. Keep the release
build below for using the app and for judging its speed.

To use the app, install a release from the
[releases page](https://github.com/sovereign-media/SovEmu.Android/releases): R8 makes Compose
several times faster than a debug build, which matters on a TV. The debug build is an app of its
own (`….debug`, "SovEmu Debug"), so it installs beside the release and never over it.

A release build of your own is signed with the release key if `~/.gradle/gradle.properties`
names it (`sovemu.keystore`, `sovemu.keystore.password`, `sovemu.key.alias`,
`sovemu.key.password`), so it installs over a published release; otherwise with the debug key,
and it can't. A sideloaded app starts out interpreted; compile it with its bundled profiles once:

```bash
./gradlew :apps:firetv:assembleRelease          # or :apps:androidtv, :apps:mobile
adb install -r apps/firetv/build/outputs/apk/release/firetv-release.apk
adb shell cmd package compile -f -m speed-profile media.sovereign.sovemu.firetv
```

### Releases

Tag a commit on `main` `vX.Y.Z-rc.N` to cut a release candidate, then tag the same commit `vX.Y.Z`
to release it; tags never move, so a bad candidate is fixed by the next `-rc.N`. `release.yml`
builds the three apps stamped with the tag's version, one APK per ABI (`arm64-v8a`,
`armeabi-v7a`, `x86_64`, `x86`; the Fire TV app ARM only) and a universal one each, signed with
the release key, and publishes them on a GitHub release whose notes list the pull requests merged
since the previous release.

### The API schema

`common/core/src/main/graphql/schema.graphqls` is a copy of SovEmu's `SovEmu.Backend/SovEmu.Server/schema.graphql`
(this repository builds on its own). When the server's schema changes, refresh it from the SovEmu
checkout this is a submodule of, and the build tells you which operations no longer fit:

```bash
./gradlew :common:core:syncSchema :common:core:test
```

### The display filters' shader

`common/stream/src/main/assets/display-filters.glsl` is a byte-for-byte copy of SovEmu's
`docs/display-filters.glsl`, the shader every client draws (`docs/DISPLAY_FILTERS.md`);
`FilterDrawer` puts each decoder output's `frame()` around it. Refresh it with the schema, and
`FilterDrawerTest` fails, inside a SovEmu checkout, if the two differ:

```bash
./gradlew :common:stream:syncShader :common:stream:testDebugUnitTest
```

## Using it

1. First-run setup (the admin account) happens in a browser at the server's address.
2. In the app, enter the server address (for example `http://192.168.1.20:8080`); the app asks it
   how to sign in (its address must be in the server's `SOVEMU_PUBLIC_URL`), then sign in. On a
   phone or tablet, *Sign in* opens the server's own sign-in page in the browser; on a TV, *Sign in
   with your phone* shows a code (and a QR code) to approve at the server's `/device` page, or
   approve it from the app on a phone (Account screen, *Sign in a TV*). The password works too,
   where the server allows it. The app keeps
   the sign-in's refresh token in its private preferences (not backed up) and the access token in
   memory; signing out revokes the sign-in on the server.
3. The server must advertise an address the phone can reach (`SOVEMU_ADVERTISE_IP`, the host's
   LAN address), with UDP 50000-50009 open.

**Controls:**
- **Gamepads:** each controller is its own player (the lowest free of 1-4, in the order they
  connect; a disconnected one frees its player). Buttons map by position by default, as on the
  web client (bottom face = B, right face = A); the left stick doubles as the D-pad on 2D systems.
- **Keyboard:** arrows, Z/X (B/A), A/S (Y/X), Q/W (L/R), Enter (Start), Shift (Select); Tab
  fast-forwards and Backspace rewinds. The keyboard and the touch controls are player 1.
- **Controllers** (in-game menu): move any device to another player for the session, and
  rebind a device's buttons by pressing an input on it: a tap of B (Escape on a keyboard)
  cancels and holding it for a second binds it; home/guide or 8 s without input also cancel.
  A mapping is for the game's system ("This system", the default, listing the console's own
  button names) or for all systems, and the page draws the console's pad next to your
  controller, lighting the button being remapped on both. Mappings are saved on the server per
  user, controller model and system, so they follow you to the web and iOS clients
  (`docs/CONTROLLERS.md` in SovEmu). In force is yours for the system, else yours for all
  systems, else the server's default (set by an admin), else the built-in one; "Reset to
  defaults" removes yours in that scope and goes back to the next.
- **Starting a game:** a loading bar, as on the web client, follows the server's start
  (`startProgress`, polled four times a second): saving your last game, starting and loading the
  emulator, then loading the game, exact when the server knows the size ("32 of 64 MB") and
  easing forward while the megabytes read count up when it does not, with the seconds from 3 s.
  The bar never moves back; a failed start shows the server's error. Once the session is ready
  the bar is full and the screen says "Starting the game" until the game's first picture arrives
  (a console's BIOS can boot for seconds first, a PS2 for 5-6 s, and continuing from a save waits
  for the core's first frame); after 20 s it adds that Back opens the menu (to quit).
  Controllers already reach the game meanwhile.
- **In-game menu:** Back, or Select+Start.
- **Stats** (in-game menu, "Show stats"; remembered): latency and stream health in a top-left
  panel of two columns, as on the web client: estimated button→pixel, measured button→frame,
  input round trip (p50 and p95), network RTT, jitter buffer, audio delay (how long sound waits
  in its buffer, and the wait it is aiming for), decode, resolution and fps, bitrate, packets
  lost, and TV game mode (`on`, `off`, or `Asked - Display does not report status` on a device
  whose TV does not say whether it switched, a streaming stick's over HDMI); then, from a server that says how it makes the stream, the codec and
  encoder (GPU or CPU, and any it fell back from), what renders the picture, the audio, run-ahead
  and this device's video decoder, with whether it decodes in low-latency mode ("low latency:
  on" or "not supported"). Under them, a graph of the last minute's measured and
  estimated latency, with the audio's delay on a scale of its own (its marks beside the
  latency's, in amber); a jewel in each line's colour sits beside its value in the rows above. *Measured button→frame* is the median time from sending an input to the
  renderer getting the frame that shows it: the first frame to enter the decoder after the
  worker's ack (the worker sends the ack just before that frame's video), matched across the
  decoder by its timestamp (or by counting frames in and out), so a decoder slower than a frame
  cannot make it read low. It leaves out the display's scan-out and the TV's own
  processing. While it is on, each once-a-second sample is also logged as logfmt
  (`adb logcat -s SovEmu.Stats`, with one `decoder=…` line per stream naming the video decoder
  and its low-latency key); off, nothing is sampled. The audio's delays are logged every ten
  seconds either way (`audio_buffer_ms`, `audio_target_ms`).
- **Low-latency decoding** (automatic): the hardware video decoder is asked to output each frame
  as soon as it is decoded wherever it supports that: `KEY_LOW_LATENCY` when it advertises
  `FEATURE_LowLatency` (Android 11+), else a known vendor key the decoder itself lists
  (Android 12+). Nothing is forced on a decoder that lists neither. The stats send the
  decoder's name and whether low latency was applied to the server.
- **Software decoding where the hardware decoder holds frames back** (automatic): a hardware
  decoder with no low-latency mode gives way to WebRTC's own software decoder where it has one
  (VP8, VP9, AV1). Measured on a Fire TV Stick (MT8696): its hardware VP8 decoder dropped 3,867
  frames of one session and showed the picture 1.9 s late; in software, none dropped and 40 ms
  from button to frame. MediaTek's own `vdec-lowlatency` key was tried there and did not help. A
  decoder named as software (`c2.amlogic.vp8.decoder.sw`) is left as it is, and is reported to
  the server as software whatever the device calls it.
- **Sound close to the picture** (automatic): the game's sound plays as game audio, in stereo,
  on Android's low-latency output; its jitter buffer may hold at most 6 packets (about 100 ms
  with the server's one packet a frame) and drains quickly after a hiccup. With the library's defaults (a voice call's: mono, and a buffer
  free to grow) sound ran 175 to 390 ms behind the picture on a Mi TV and a Fire TV Stick; with
  these, about 90 to 100 ms on the stick.
- **Inputs as they happen:** a press is sent when it changes, not at the next look (every 4 ms).
- **Capabilities** (automatic): with every stream's offer the app tells the server what this
  device can decode and show, as one complete document (`Capabilities`, version 1): for each of
  WebRTC's video codecs the decoder it would use here (hardware or software, with a low-latency
  mode or not, and its name), and the screen's size and refresh rate. The server keeps it against
  this sign-in and picks each session's codec from it (sovereign-media/SovEmu#184). One line in
  logcat (`adb logcat -s SovEmu.Stats`, `capabilities decoders=…`) shows what was sent.
- **Display filter** (in-game menu; the Account screen's *Display filters* for every system):
  how the game's system is drawn, as SovEmu's `docs/DISPLAY_FILTERS.md` defines them: Sharp
  pixels (the default), Smooth, Scanlines, CRT, Handheld LCD or Composite. One choice per system,
  saved on the server, so the web and iOS clients draw it too; a filter the app does not know is
  drawn sharp. Picking one in a game resumes it with the new filter. Each is one shader pass
  over the screen (`FilterDrawer`), compiled the first time it is drawn, with no work on the CPU
  per frame beyond its uniforms: straight from a hardware decoder's image, and from a software
  decoder's Y, U and V planes once they are converted to RGB at the frame's own size (one small
  pass into a texture made once), so every read of the frame is one texture read either way.
- **Fast-forward:** hold Select+R.
- **Rewind:** hold Select+L.
- **Touch controller:** shown by default; hide it from the menu.


**Menus:**
- **Music:** the server's tracks (`menuMusic`: signed URLs, streamed through the app's HTTP
  client; the app ships none) play in the menus, shuffled; it stops in a game and in the
  screensaver. The list is read again before the music starts once it is an hour old, so a signed
  URL is never used past its expiry. Switch it off on the Account screen's Settings tab.
- **Screensaver:** after 5 minutes without input (3, 5, 10 or off, on the Account screen's
  Settings tab), random games' video snaps play with their name, system, release date and
  players along the bottom. Any button ends it. The app keeps the screen on while it is open.
- **Scan lines:** a CRT look over the menus (account menu).
- **TV game mode** (account menu, on by default): asks the TV for its game picture mode (ALLM,
  minimal post-processing) for as long as the app is on screen, not per game, since some TVs
  blink at each switch. Off, the TV keeps its own picture mode. The low-latency Wi-Fi lock is
  separate and held only while a game plays.
- **Continue playing** (Home): a card opens the game's panel over Home, to Continue from the
  auto save or Start over; Back closes it onto the same card. The hero's Play starts at once.

## Licence

Free software under the [GNU Affero General Public License v3.0 or later](LICENSE)
(`AGPL-3.0-or-later`), as the SovEmu server is. You may use, change and share it; if you give
others a modified version, or run one they use over a network, you must offer them its source.
Its dependencies keep their own licences.

# AirPong (Android)

Table tennis swing trainer and rally simulator. Hold the phone like a paddle handle and swing.
The game is `app/src/main/assets/index.html`; `MainActivity.java` hosts it in a WebView and feeds it the
gyroscope and accelerometer directly, so there is no browser "motion permission" to be denied.

## Get the APK (pick one)

**A. GitHub (no installs on your computer)**
1. Create a new GitHub repository and upload everything in this folder (keep the `.github` folder).
2. Open the repo's **Actions** tab, run **Build APK** (it also runs on every push).
3. When it finishes, download the **AirPong-apk** artifact, unzip it, and you have `app-debug.apk`.

**B. Android Studio**
1. File > Open > select this folder, let Gradle sync.
2. Build > Build Bundle(s) / APK(s) > Build APK(s). The file lands in `app/build/outputs/apk/debug/`.

**C. Command line** (needs JDK 17 and the Android SDK with platform 35)
`./gradlew assembleDebug` then `app/build/outputs/apk/debug/app-debug.apk`

## Install
Copy the APK to the phone, open it, and allow "install unknown apps" for your file manager or browser when asked.
The debug-signed APK is fine for personal use. For the Play Store, make a release keystore (see `app/build.gradle`).

## Live tracking, calibration and spin (v2)
- **Live paddle**: the Train and Sim screens draw a 3D paddle that follows the phone (or controller) in real time.
- **Calibrate** (Train screen, or Settings > Motion): hold the phone still in your ready pose, handle down, paddle face
  toward the table, and tap Calibrate. **Re-zero view** re-centres yaw (there is no magnetometer, so yaw drifts slowly).
- **Spin comes from your stroke**: the paddle's velocity at contact, split into the part along the face normal (power)
  and the part across the face (brush). Brush up = topspin, down = backspin, sideways = sidespin; the more closed or open
  the face, the more the brush counts. Spin bends the ball in flight, kicks it on the bounce, and the opponent's heavy
  spin comes back at you with a label ("Incoming: Topspin").
- **Controller as racket**: Settings > Motion > Source = Controller. Needs Android 12+ and a pad whose gyro Android
  exposes (PS4 DualShock / PS5 DualSense over Bluetooth work in most cases). If none is found it falls back to the phone.
  Face axis can be flipped in Settings if the paddle looks backwards. Always calibrate after switching source.

## Landscape, first-person view and walking (v3)
- The app is locked to landscape so you can mirror it to a TV. The Sim is a first-person view of a plain club room with a green table,
  a net, an opponent and your own red paddle in hand, which follows the live phone/controller tracking.
- **Set table edge**: stand at the real-life spot you want as the table's near edge, hold your ready pose, tap it (or Y / Triangle on a pad).
  That anchors the virtual table to that spot and re-calibrates the paddle.
- **Move around** (Sim screen, "Move" menu): *auto* (assist slides you to the ball; using the stick/keys switches to manual),
  *manual* (on-screen stick, controller left stick / D-pad, WASD or arrows), *walk (steps)* (experimental: counts your real steps from
  the phone's accelerometer and moves you ~0.65 m each, in the direction the paddle face was pointing while still).
  Phone sensors cannot give true position, so step counting is an approximation and drifts; re-tap Set table edge if you get lost.

## How it plays
- **Train**: Whip mode only plays the ping when the paddle head is really moving; Rally mode pings every swing.
- **Sim**: the ball must bounce on your half, then swing while it is in the glowing zone behind the table.
  Timing picks the side, how sharply you swing picks the depth (too hard sails long).

## Where things are
- Game logic, UI, physics: `app/src/main/assets/index.html` (single file; the pure logic sits between `PURE:BEGIN` / `PURE:END`).
- Sensor bridge: `MainActivity.java` sends `[[tMs, wx, wy, wz, ax, ay, az], ...]` to `window.__airMotion`, from the phone or
  the controller (`AirBridge.startSource('phone'|'controller')`, `hasController()`).
- Spin/physics constants: `SPIN_PER_MS`, `KM` (Magnus) and `POWER_VREF` in `index.html`; tune these on a real device.
- If a replay looks mirrored on your phone, flip a sign in `SENSOR_SIGN` in `index.html`.
- Tuning knobs in `SPORTS.tabletennis` (paddle length `L`, thresholds `startV` / `hitV`) and `POWER_A0` / `POWER_A1`.
- Rename the app: `android:label` in the manifest and `APP_NAME` in `index.html`.

Note: this project was assembled where the Android SDK was not available, so the Java and Gradle files were
syntax-checked but not compiled there (controller sensor code especially is unverified on real hardware). The game itself was tested in a browser, including the native-bridge path with a simulated gyroscope.

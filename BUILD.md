# rePod – how it works and how to build it

For installing rePod, see the [README](README.md).

## How it works

rePod is a Device Owner kiosk. It is set up once on a factory-fresh phone by QR code and then runs in Android's managed Lock Task mode: Home, Recents, notifications and other apps are out of reach. The display sleeps to save power, and waking it returns straight to rePod. The phone's own Android screen lock (PIN, pattern, password or enrolled biometrics) protects the options and leaving the kiosk; rePod never sees or stores it.

- **Setup by QR code.** Android 7.1.1+ (minSdk 24; Android 7.0 lacks the root certificate GitHub's download host uses). Tap the welcome screen six times and scan the QR code. Android downloads the signed APK, checks its certificate and makes rePod Device Owner. `ProvisioningActivity` answers Android 12+'s `GET_PROVISIONING_MODE` (fully managed only) and `ADMIN_POLICY_COMPLIANCE`.
- **Kiosk.** Lock Task without system features. During the session device policy disables camera, screen capture and new windows; the previous values come back on exit. Android's original launcher stays installed. *Options → Remove kiosk setup* restores the policies and clears Device Owner without erasing data.
- **Options.** Long-press the rePod logo in the header. Android asks for the device credential, then the options open. They close after three minutes without a touch and when the screen turns off. *Leave* inside the options returns to Android.
- **Library.** Albums and approved Spotify items share one grid, sorted naturally (023 < 024 < 049). Administrator-defined categories nest and appear as large tiles before the albums at each level; every item appears once, at its deepest category. 50 built-in, procedurally drawn covers (`ui/components/CoverArt.kt`) plus your own images.
- **Playback.** Media3, offline, with saved positions and playback with the display off. Every media ID is revalidated by the service. Fine volume applies real player gain between Android's native steps; the administrator sets a maximum, and the player's 100 % is that maximum.
- **Options over Wi-Fi.** *Options → Options over Wi-Fi* starts a small web server, announced as `repod.local` (the IP address and a QR link work too). It keeps running in the background, also with the screen off (a foreground service holds a wake and Wi-Fi lock only while it runs), and ends after 15 minutes without a request from the browser, or with *End* in the browser, on the phone or via the Wi-Fi symbol in the header. Any browser on the same network can, after entering the 6-digit code shown on the phone:
  - upload files or whole folders (each folder becomes an album, `cover.jpg`/`folder.jpg` its cover),
  - approve albums, create, rename, nest and delete categories and assign albums to them,
  - manage a cover library and choose covers for albums and categories,
  - set up Spotify: enter the Client ID, approve your own playlists and albums and sort them into categories, disconnect (signing in to Spotify itself happens once on the phone),
  - set the maximum volume,
  - download a backup of all of this and restore it (albums are found again by folder or title; music files are not part of the backup).

  Only private-network clients are accepted, five wrong codes rotate the code, writes must come from the page itself, and the server never hands out music files, the Spotify token or other device data. Leaving or removing the kiosk and updates are only possible on the phone.
- **Spotify (optional, personal use).** Playback runs in the official Spotify app through the App Remote SDK (Apache 2.0). Your own playlists and saved albums are read through the Web API with PKCE. Every administrator uses their *own* Spotify developer app; no Client ID or secret ships with rePod. Only the Client ID, the refresh token and approved Spotify URIs are stored; titles and artwork stay in memory. Requires Spotify Premium.
- **Updates.** *Options → Check for updates* is the only connection rePod starts on its own: it reads the latest release of this repository, downloads `RePod.apk`, refuses other packages and older versions and installs it with `PackageInstaller`. No background checks, no telemetry.
- **Languages.** English and German.

Not supported: Android 5/6 (no QR provisioning), USB file transfer (cannot be limited to one folder without root).

## Build

JDK 17 and an Android SDK with `platforms;android-36` and `build-tools;35.0.0`. Set `ANDROID_HOME` or put `sdk.dir=/absolute/path/to/sdk` into an (ignored) `local.properties`.

```bash
./gradlew --no-daemon :app:assembleDebug :app:lintDebug
```

Release builds are signed with a key that is not part of this repository. The provisioning QR code pins that key's certificate.

```bash
./gradlew --no-daemon -Prepod.signing=/absolute/path/to/signing.properties :app:assembleRelease :app:lintRelease
```

`signing.properties` contains `storeFile`, `storePassword`, `keyAlias` and `keyPassword`.

The debug application ID is `org.repod.app.debug` (install with `adb install -t`); the release ID is `org.repod.app`. For a factory-fresh test device without accounts: `adb shell dpm set-device-owner org.repod.app.debug/org.repod.app.devicepolicy.RePodAdminReceiver`.

## Licence

GNU GPL v3.0 with the name and logo reserved, see the [README](README.md#source-code-and-licence) and [LICENSE](LICENSE).

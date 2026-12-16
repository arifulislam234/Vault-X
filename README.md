# Vault X

**Your Files. Your Cloud. Your Control.**
Android file manager + Telegram cloud drive (Bot API **or TDLib**) + self-hosted sharing with Cloudflare tunnel (Kotlin, Jetpack Compose, Material 3).
Package `com.dparadox.vaultx` · minSdk 26 · compile/targetSdk 34

## Screenshots

<table>
  <tr>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="Files home"><br>Files home</td>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="Telegram cloud"><br>Telegram cloud</td>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="Share links"><br>Share links</td>
  </tr>
  <tr>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="200" alt="Tools"><br>Tools</td>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="200" alt="Tools and settings"><br>Tools and settings</td>
  </tr>
</table>

## Core features

| Area | What it does |
|---|---|
| Files | Browse internal + SD/USB, list/grid, sort (newest first by default), hidden files, search, multi-select, copy/cut/paste (also into several folders at once), rename, new file/folder, properties, favorites, recents, storage rings, quick access (Images, Videos, Audio) and categories (New files, APK, Documents, your own shortcuts) |
| System file access | Optional **Root or Shizuku** (Settings): list, open, copy, rename and delete inside Android/data and Android/obb |
| File picker | Other apps' "choose a file" can open Vault X's own screens (system picker → side menu → **Vault X**), with multi-select and file-type filtering. Vault X can also be listed as a read-only provider in the system picker (Settings → File picker for other apps). Inside Vault X an in-app picker replaces the system one (Drive upload, vault / keystore / database import) |
| APK manager | Tools → **APK manager**: installed apps (name, icon, version, size, install date) and the .apk files on the storage; install, uninstall, extract / back up an app's APK (split apps become one `.apks` bundle), share, open app info. Never overwrites the original or an earlier backup |
| PDF tools | Tools → **PDF tools**: images to one PDF (A4 or picture-size pages), merge PDFs in the order you choose, split a PDF by page range (`1-3, 5, 8-`, one file per range or all in one). Results are new files with a progress bar and Cancel |
| Media compressor | Tools → **Media compressor**: photos (quality, longest side, JPEG or WebP) and videos (resolution, bit rate, MP4/H.264 via Media3 Transformer). Runs in the background with a notification and Cancel, shows before / after sizes, never overwrites the original |
| Recycle bin | Delete → bin, restore, delete forever, auto-clean 7/15/30 days; every delete asks "Delete permanently?" |
| Archives | Create ZIP / 7Z / TAR.GZ; extract ZIP / 7Z / TAR / TAR.GZ / TGZ / GZ (zip-slip safe); browse, rename, move and delete inside a zip without extracting. No RAR |
| Telegram cloud | Bot API or **TDLib** (your own account). Upload queue with pause / resume / retry, folder structure kept, several channels at once, big files in parts, scheduled auto-backup with de-dup, restore service, upload history, pinned database backup, optional AES-256-GCM encrypted upload (`.vxenc`), Edit caption / Resend / Delete from Telegram |
| Media upload | Cloud → **Media**: every folder with photos, videos or audio; tick whole folders and channels, upload once or turn on auto upload |
| Stream | Cloud → **Stream**: videos in your channels (or a pasted t.me link of a public channel / group) play in the browser straight from Telegram, no download; works on other devices on the same Wi-Fi |
| Share | Per-link server: password or username + password, expiry, folder browser with search, range downloads, wrong-password kill, logs, pause/resume; LAN URL plus a public tunnel (your own domain, Cloudflare quick tunnel, SSH fallback) |
| Viewers | Image (swipe, zoom, rotate), video (Media3: playlist, speed, subtitles, resume, gestures), music with background playback, PDF (night mode, go to page), text/code editor (find & replace, save / discard prompt) |
| Tools | Storage analyzer, AES-256-GCM vault (Keystore), app lock (biometric / PIN), themes (Material You / light / dark / AMOLED), FTP server, Google Drive browser (no Google Play services), Cache cleaner (Root / Shizuku), Tunnel console |
| Updates | Settings → App updates: GitHub repository link, automatic check, list of newer releases, download in the browser |
| Safety | Haptic feedback, exit confirmation, crash report with a Copy button after a crash |

Files uploaded in one Telegram mode can only be downloaded in the same mode (file IDs differ).

## Open and run (no manual setup)
1. Open this folder in **Android Studio Koala (2024.1.1) or newer**.
2. Let Gradle sync. It downloads automatically:
   - **Gradle 8.7** (from `gradle-wrapper.properties`; Studio does not need the wrapper JAR for this)
   - the Android SDK pieces Studio asks to install (accept the prompt)
   - all libraries from Google/Maven Central
   - **TDLib 1.8.61** → `com.github.fazilus:tdlib-android:1.8.61` from JitPack (same artifact as Paradox Uploader), arm64-v8a + armeabi-v7a
   - **cloudflared** (latest, ARM64) → Gradle task `fetchCloudflared` runs before every build and saves it as `app/src/main/jniLibs/arm64-v8a/libcloudflared.so`
3. Press Run. On first launch grant **All files access**.

Command line: `./gradlew assembleDebug` (wrapper included).

> Generated without a compiler in the loop. If sync/build prints an error, paste it to Claude and it gets fixed.

### Things that still need you (cannot be automated)
- **Telegram API ID + API hash** for TDLib mode: free, from https://my.telegram.org → *API development tools*. Type them once in the app (Settings → Telegram → TDLib), then log in with your phone number/code. (No API ID is needed in *Bot API* mode, only a bot token.)

### Honest notes about the auto-downloaded parts
- **TDLib:** Telegram publishes no official Maven artifact. This uses a community prebuilt AAR on Maven Central (single maintainer, new). `:+` means newest version, which can change the API; to freeze, replace `+` with an exact version in `app/build.gradle.kts`. A JitPack alternative is listed next to it. If imports `org.drinkless.tdlib.*` fail, that artifact uses a different package and `TdlibClient.kt` needs a small change.
- **Tunnel console (no Termux needed):** Share tab → *Tunnel console* is a built-in mini terminal. *Go live* starts a tunnel to any local port and shows the public URL; preset buttons (version, binary info, DNS check, network, ping) help debug. Custom commands run via `sh -c` inside the app sandbox (`$CF` = cloudflared path).
- **Tunnel fallbacks:** cloudflared often cannot resolve DNS on Android (no `/etc/resolv.conf`; apps cannot bind port 53 either, so no shim is possible). The app therefore falls back to a pure-JVM SSH tunnel (localhost.run, then serveo.net) that logs in with an app-generated key. Console button: *SSH live*. A Termux-built cloudflared does NOT fix the DNS issue.
- **cloudflared:** the official `linux-arm64` build is downloaded. On some Android builds its DNS lookup can fail (no `/etc/resolv.conf`). If tunnels never get a URL, use a Termux/NDK `GOOS=android` build via `tools/install_cloudflared.sh <binary>`; links still work on your local Wi-Fi without it. Download is skipped silently when offline.

## Signed release build
Put your keystore at the project root as `mykeystore` (or set `VAULTX_KEYSTORE` to its path), then:
```
export KEYSTORE_PASSWORD=... KEY_ALIAS=key0 KEY_PASSWORD=...
./gradlew assembleRelease
```

## Share links: login and background
- Optional **username + password** (or password only). Browsers get a login form; wget/curl/players can use HTTP Basic auth. 3 wrong tries disables the link.
- Links keep running in the background: foreground service (specialUse, no 6 h limit), CPU wake lock, Wi-Fi lock, "Stop sharing" notification action, and the SSH tunnel auto-reconnects (the public URL may change after a reconnect; the link card updates). The Share tab asks you to allow unrestricted battery use; on Realme/Oppo/Xiaomi also enable Auto-start in App settings.

## Not included yet
Dual-pane view, WebDAV server, treemap, two-way sync, folder-as-zip on the share page, SQLCipher database.

## Layout
```
data/db        Room · data/files FileOps+TrashRepo · data/telegram TelegramApi, TdlibClient, TgBackend/TgRouter
data/Settings  DataStore (token + API hash stored Keystore-encrypted) · security/Crypto AES-GCM
work/          upload worker, backup worker + scheduler · share/ Ktor server, tunnel, manager, service
ui/            MainActivity (lock + permissions), AppRoot (nav), theme, screens/
```

## Design system (v2 redesign)

- `ui/theme/Theme.kt` – brand palette (`VxPalette`), spacing scale (`VxSpace`), status colours (`LocalVxStatus`),
  typography and shapes. Modes: System, Light, Dark, AMOLED (true black). Brand colours are always used so Vault X stays recognisable.
- `ui/components/VxComponents.kt` – reusable `VxHeader`, `VxSectionLabel`, `VxCard`, `VxListRow`, `VxIconTile`,
  `VxStatusPill`, `VxUsageBar`, `VxEmptyState`.
- Bottom navigation: Files · Cloud · Share · Tools · Settings. Media moved into Tools → Media library.
- Logo: `branding/vaultx-logo.svg` (+ adaptive & themed-monochrome launcher icon in `res/`).

## Changelog
Every version is listed in [CHANGELOG.md](CHANGELOG.md).

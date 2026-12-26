# MyTeleDrive

A personal, single-user Android app that turns **your private Telegram channel into your own cloud drive**.
Upload photos, videos, PDFs, ZIPs, APKs and documents straight from the phone (up to Telegram's 2 GB-per-file limit),
see them in a Drive-like list, download them back, share files into the app from any other app, and auto-backup a folder.

- No server, no Firebase, no VPS, no bot, no analytics.
- The phone talks **directly to Telegram** using the official [TDLib](https://github.com/tdlib/td) (MTProto user API) with your own `api_id` / `api_hash`.
- Just for you: one account, one channel, installed by sideloading the APK.

---

## 1. Install the APK on your phone

1. Download `app-release.apk` (or `app-debug.apk`) from the GitHub release / CI artifact of this repo (or build it yourself, see §7).
2. Copy it to your phone and tap it to install. Android may ask you to allow installs from your browser/files app — allow it once.
3. Open **MyTeleDrive** and do the one-time setup (§2). That's it.

> The release APK is signed with the debug key (personal use). If you later rebuild with your own keystore, uninstall the old build first, because signatures won't match.

## 2. First-run setup (one time, ~2 minutes)

You need your own Telegram API credentials — they are free:

1. On a PC browser open [my.telegram.org](https://my.telegram.org) → **API development tools**.
2. Create an app (any name, e.g. `MyTeleDrive`, platform **Android**). Telegram shows you **`api_id`** (number) and **`api_hash`** (32-char hex). Keep them private — treat `api_hash` like a password.

In the app's first-run form enter:

| Field | What to enter |
|---|---|
| `api_id` | The number from my.telegram.org |
| `api_hash` | The hash from my.telegram.org |
| Phone number | Your number **with country code**, e.g. `+91 98765 43210` |
| Channel (optional) | Leave **blank** → the app finds or creates a private channel named **"My TeleDrive"**. Or paste a channel `@username` / numeric id (`-100…`) |

Then:

3. Tap **Save & continue** → **Send code**.
4. Telegram sends a sign-in code (it appears as a message from Telegram in your chat list, or by SMS). Type it in → **Verify code**.
5. If your account has a **two-step verification password** (Settings → Privacy → Two-Step Verification), enter it as well.
6. You're in. The app scans the channel history once and shows every file already there (including files you uploaded from a PC companion app).

🔒 **Security:** credentials are stored **only on this phone**, in encrypted storage (AndroidX Security / Keystore), never compiled into the APK and never committed to GitHub. The TDLib session database on disk is encrypted with a random key kept in that same secure storage. Log in once — the session persists across restarts.

## 3. Using the app

### Files (home)
- Drive-like list: icon by type (photo/video/audio/PDF/ZIP/APK/doc), name, size, date. Storage stats (file count + total size + channel name) at the top.
- **Search** filters by file name. **Pull down** to refresh (re-scans the channel).
- Tap a file → sheet with **Download** (saved to `Downloads/MyTeleDrive` on the phone + a "download finished" notification), **Share** to other apps, details, and **Delete from Telegram** (with confirmation).
- **＋ button** (bottom right) picks one or many files of any type and queues them. Uploads run one-by-one with per-file progress (bytes sent / %), a foreground notification, and automatic retry on Telegram's `FLOOD_WAIT` rate limit with a visible countdown. Failures get a **Retry** button.

### Sharing INTO MyTeleDrive
From WhatsApp, Gallery, Files, Camera… tap **Share → MyTeleDrive**. The file uploads to your channel in the background (progress notification). It then appears in the file list.

### Sharing OUT of MyTeleDrive
Tap a file → **Share**. If it isn't on the phone yet it downloads first and then opens the Android share sheet.

### Auto-backup (Settings)
1. Settings → **Auto-backup** ON.
2. **Select backup folder** (e.g. `DCIM/Camera` or `Download`) — Android's storage picker grants the app persistent access to just that folder.
3. **WiFi only** is ON by default (uses Android's `UNMETERED` network constraint).
4. A WorkManager periodic job checks every **15 minutes** (and a scan also runs when you open the app): new files (not already uploaded — same name + size) upload in the background.

> Android battery optimisation may delay background runs a little. For very reliable backups you can exempt MyTeleDrive from battery optimisation (Settings → Apps → MyTeleDrive → Battery → Unrestricted).

### Settings
- Shows masked `api_id`/`api_hash`, phone, and channel; **Change channel** re-points the app to another channel.
- WiFi-only / auto-backup toggles, backup folder, **Clear cache**, **Log out** (deletes the local Telegram session; files remain in Telegram), and **Reset credentials** (backs you to first-run setup).

## 4. How the Telegram parts work

- **TDLib** (`org.drinkless.tdlib`, prebuilt AAR — see §7) does all MTProto work in-process on the phone: phone/OTP/2FA login, channel creation, document upload/download (up to 2 GB), message deletion, history scanning, upload progress (`RemoteFile.uploadedSize`), and FloodWait reporting.
- **Storage channel**: a private Telegram channel (created automatically if needed). Files are sent as document messages, so they also appear when you open the channel in any other Telegram client.
- **Local index**: Room table `tele_files` (message id, remote file id, name, size, MIME, date, status, local path…) mirrors the channel so the list is instant and offline-searchable. Pull-to-refresh reconciles it.
- **Upload pipeline**: picker share URIs are copied to the app cache (TDLib needs a real path; cache copies of finished uploads are deleted), then sent sequentially by `UploadManager` inside a foreground service.
- **Downloads** land in the public `Download/MyTeleDrive` folder via MediaStore (no storage permission needed on modern Android).

## 5. Project structure

```
app/src/main/java/com/teledrive/my/
  MainActivity.kt            login gate + bottom-tab scaffold
  MyTeleDriveApp.kt          app singletons, session restore
  data/
    TeleFile.kt              Room entity (tele_files)
    FileDatabase.kt          Room DB + DAO
    SettingsStore.kt         encrypted prefs (credentials, channel, backup)
  telegram/
    TdlibClient.kt           TDLib: auth, channel resolve/create, history, upload/download/delete
    UploadManager.kt         sequential upload queue, progress, FloodWait retry, wake lock
  service/
    UploadService.kt         foreground service + progress notification
    Notifications.kt         notification channels/helpers
  worker/
    BackupWorker.kt          WorkManager periodic auto-backup + SAF folder scanner
  receiver/
    ShareActivity.kt         ACTION_SEND / SEND_MULTIPLE target
  ui/
    Theme.kt  Components.kt  LoginScreen.kt  HomeScreen.kt  SettingsScreen.kt  AppViewModels.kt
```

Stack: Kotlin, Jetpack Compose + Material 3 (Telegram-style dark theme), MVVM + StateFlow, Room,
WorkManager, Coil (photo thumbnails), SAF, minSdk 26, targetSdk/compileSdk 34.

## 6. Known limits (v1)

- One file per Telegram message, uploads processed one at a time; Telegram's own per-file limit is 2 GB (larger files are rejected by Telegram — splitting >2 GB files is a planned v2 feature).
- Channel history sync scans the newest 1000 file messages on first login / refresh.
- SAF backup files are copied through the app cache before upload, so keep some free space for big videos.
- Login supports phone + OTP + two-step password. QR-code and email-code logins are not supported.
- Auto-backup runs on WorkManager's schedule (typically every 15 min, subject to Android battery rules) — not instant.
- File-at-rest password encryption (`.enc` uploads) and a SAF DocumentsProvider are planned v2 features, not in this build.

### Optional: pre-configure credentials in the build

Instead of typing credentials on the phone, a personal build can pre-fill them
(the setup form is then skipped and the app goes straight to OTP login):

- **Android Studio / local build:** put these lines in the git-ignored
  `local.properties` file in the project root (never commit real values):

  ```properties
  telegram.apiId=YOUR_API_ID
  telegram.apiHash=YOUR_API_HASH
  telegram.phone=+91XXXXXXXXXX
  # telegram.channelRef=    (optional; blank = auto-create "My TeleDrive")
  ```

- **GitHub Actions:** add repository secrets named `TELEGRAM_API_ID`,
  `TELEGRAM_API_HASH`, `TELEGRAM_PHONE` (and optionally `TELEGRAM_CHANNEL_REF`)
  under *Settings → Secrets and variables → Actions*. The workflow passes them
  to the build as environment variables.

Values land in `BuildConfig` fields and are copied into the app's encrypted
storage on first launch. Changing/resetting credentials in the app's Settings
still works afterwards.

## 7. Build it yourself (Android Studio / CLI)

Requirements: Android Studio (Ladybug or newer) or JDK 17 + Android SDK 34. Internet is needed **once** for the first build (Gradle + dependencies + the TDLib AAR below).

**TDLib note:** upstream TDLib no longer ships prebuilt Android binaries in its repo, so the build automatically downloads a prebuilt AAR (official upstream sources, TDLib 1.8.72, built by the [FaiBah/TDLibAndroidPrebuilt](https://github.com/FaiBah/TDLibAndroidPrebuilt) project) to `app/libs/tdlib.aar` via the `downloadTdlibAar` Gradle task. To upgrade: change `tdlibAarUrl` in `app/build.gradle.kts`, delete `app/libs/tdlib.aar`, rebuild.

```bash
git clone https://github.com/bharatweb92-lab/ulstorage.git
cd ulstorage
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk   (debug-signed, installable)
./gradlew assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk
```

…or open the folder in Android Studio → ▶ Run, or **Build → Build APK(s)**.

CI: pushing any branch runs `.github/workflows/build-apk.yml`, which builds both APKs and uploads them as artifacts.

## 8. Troubleshooting

- **No sign-in code?** Codes are delivered by Telegram itself (look in your Telegram chats, including archived, or SMS for some numbers). Wait a minute and tap **Resend code**. Too many attempts triggers Telegram's FloodWait — the app shows the countdown.
- **`api_id/api_hash rejected`?** Re-copy them from my.telegram.org (no spaces). The hash belongs to the api_id from the same app entry.
- **Upload stuck at 0%?** The first upload right after login can take a moment while TDLib connects; check the progress notification. FloodWait retries are automatic — don't force-close.
- **Downloads not in Gallery?** They are in `Files → Downloads → MyTeleDrive` (they are documents; photos/videos will also be indexed by MediaStore).
- **Auto-backup didn't run?** Check: folder still selected, toggles ON, you're on Wi-Fi (if WiFi-only), and the app is not battery-restricted. Opening the app triggers an immediate scan.
- **"already exists" / duplicate files in channel?** Auto-backup skips same name+size files already indexed; manual uploads always upload a new copy (by design).

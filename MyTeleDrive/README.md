# MyTeleDrive

Personal-use-only Android cloud drive powered by your **private Telegram channel** using official **TDLib** (MTProto User API — supports files up to 2 GB).

No server. No VPS. No Firebase. No Bot API 20 MB limit. No ads or analytics.

---

## Features

- **One-time Telegram login** (Phone number + OTP + optional 2FA password), persistent encrypted session on device
- **Auto-find / Auto-create private channel** named `"My TeleDrive"` (or configure your own channel ID / `@username`)
- **Full channel history sync** (scans up to 1,000 messages on first login & pull-to-refresh so existing files from PC Tele2Drive appear too)
- **Google Drive–style dark file list** with file-type icons, thumbnails, sizes, upload dates, and live search
- **Separate Files, Gallery & Videos tabs** — 3-column auto-loading photo Gallery grid, 2-column Video grid, and Files tab with filter chips (`All`, `PDF`, `Docs`, `Audio`, `ZIP`, `APK`)
- **All-rounder built-in viewer** — tap any uploaded file to open it right inside the app:
  - **Photos / Images:** Fullscreen zoomable viewer with swipe pager, pinch-to-zoom & double-tap zoom
  - **Videos:** Built-in Media3 ExoPlayer with full controls
  - **Audio:** Built-in Media3 ExoPlayer with seek bar & ±10s skip
  - **PDFs:** Built-in `PdfRenderer` multi-page viewer with pinch-to-zoom & page indicator
  - **Text / Code / JSON / MD / CSV:** Built-in selectable monospace viewer
  - **Any other format (DOCX, XLSX, PPTX, ZIP, APK, etc.):** Seamless **Open with...** launcher via `FileProvider`
- **Multi-file upload** via `+` button (Storage Access Framework)
- **Android Share Sheet integration** (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`) — share directly from WhatsApp, Gallery, Files, or Camera to MyTeleDrive
- **Sequential upload queue** with Foreground Service notification, real-time progress bar, retry on failure, and **FloodWait countdown + auto-retry**
- **Auto-Backup Folder** (SAF `OpenDocumentTree`) — checks every 15 min via WorkManager and on app open; **WiFi-Only toggle** (ON by default); skips duplicates
- **Download to `Downloads/MyTeleDrive`** with completion notification
- **One-tap Download All (v2.1.0)** — tap **Download All Photos / Videos / Files** (or the top-bar download icon) and every backup file in that group downloads at once into separate phone folders: Photos → `Pictures/Adrive`, Videos → `Movies/Adrive`, Audio → `Music/Adrive`, Documents & PDFs → `Documents/Adrive`, ZIP/APK/Others → `Download/Adrive`. Original backup folders are preserved inside, progress + Cancel are shown, and files already on your phone are skipped automatically
- **Delete from Telegram channel** + local DB (with confirmation dialog)
- **Share files out** to other apps via `FileProvider`
- **V2 Bonus: Optional AES-256-GCM encryption** (chunked/streaming, files stored as `.enc` in Telegram)

---

## How to Install the APK

1. Copy `app-debug.apk` (or `app-release.apk`) to your Android phone.
2. Tap the APK file in your Files app.
3. If prompted, enable **Install unknown apps** for your Files app / browser.
4. Tap **Install** and open **MyTeleDrive**.

*(Requires Android 8.0 / API 26 or newer. Supports `arm64-v8a`, `armeabi-v7a`, and `x86_64`.)*

---

## How to Enter `api_id` and `api_hash`

For security, **no credentials are hardcoded in this public repository**. You have two easy options:

### Option A: Enter inside the app (easiest!)
1. Open **MyTeleDrive**.
2. On first launch, enter:
   - **API ID** (from [my.telegram.org](https://my.telegram.org))
   - **API Hash** (from [my.telegram.org](https://my.telegram.org))
   - **Channel** (optional — leave blank to auto-find or create `"My TeleDrive"`)
3. Tap **Save & Connect**. Values are stored locally using **EncryptedSharedPreferences** (Android Keystore).
4. You can change them anytime in **Settings → API Credentials**.

### Option B: Pre-fill at build time via `local.properties`
1. Copy `local.properties.example` to `local.properties`.
2. Fill in `TELEGRAM_API_ID`, `TELEGRAM_API_HASH`, `TELEGRAM_PHONE`, and optionally `TELEGRAM_CHANNEL`.
3. `local.properties` is gitignored so your credentials are never committed.

---

## How to Login

1. Enter your phone number with country code (e.g. `+91 9876543210`) and tap **Send OTP Code**.
2. Enter the verification code sent to your Telegram app or SMS.
3. If you have Two-Step Verification enabled, enter your 2FA password.
4. Your session is saved on-device — you won't need to log in again unless you tap **Settings → Logout**.

---

## How to Use Download All (Restore to Phone)

1. Open **Gallery** and tap **Download All Photos** — every uploaded picture downloads in one tap to `Pictures/Adrive` and appears in your Gallery app. Same idea in **Videos** (`Movies/Adrive`) and **Files** tab (**Download All Files** sorts everything automatically).
2. Tap the **download icon** in the top bar to pick a specific group instead: All files, Photos, Videos, Audio, Documents & PDFs, or ZIP/APK & Others — each group shows its file count, total size, and destination folder.
3. Watch overall progress (`12/120 files • size • current file`) on the progress card or notification shade; tap **Cancel** anytime. A completion notification summarizes downloaded / already-on-phone / failed counts.
4. Files already present in the destination folder (same name + size) are **skipped**, so tapping Download All again only fetches what's missing. Original folders from Full-Phone Backup are kept as sub-folders (e.g. `Pictures/Adrive/DCIM/Camera/...`).

---

## How to Use Auto-Backup

1. Open **Settings → Select Backup Folder** and pick a folder (e.g. `DCIM/Camera` or `Download`).
2. Turn ON **Auto-Backup Folder**.
3. Keep **WiFi Only** ON (default) to avoid mobile data usage.
4. MyTeleDrive checks for new files every 15 minutes in the background (and when you open the app), skipping files that have already been uploaded.
5. Tap **Backup Now** anytime to trigger an immediate scan.

---

## Optional AES-256-GCM Encryption (V2)

1. Open **Settings → AES-256-GCM Encryption**.
2. Turn ON **Encrypt new uploads** and set a password.
3. New uploads are encrypted locally in 1 MB chunks before leaving your phone and saved as `.enc` in Telegram.
4. Downloads and shares automatically decrypt when your password is saved in Settings.
5. **Keep your password safe** — encrypted files cannot be recovered without it.

---

## How to Build in Android Studio

1. Open Android Studio (Ladybug / 2024.2 or newer).
2. Choose **File → Open...** and select the `MyTeleDrive` folder.
3. Wait for Gradle Sync to finish (dependencies including prebuilt TDLib AARs download automatically from Maven Central).
4. (Optional) Create `MyTeleDrive/local.properties` from `local.properties.example` with your API keys.
5. Build APK via **Build → Build Bundle(s) / APK(s) → Build APK(s)**, or in terminal:
   ```bash
   cd MyTeleDrive
   ./gradlew assembleDebug
   ./gradlew assembleRelease
   ```
6. Output APKs:
   - Debug: `MyTeleDrive/app/build/outputs/apk/debug/app-debug.apk`
   - Release (debug-signed for personal install): `MyTeleDrive/app/build/outputs/apk/release/app-release.apk`

---

## Project Structure

```
MyTeleDrive/
  app/src/main/java/com/teledrive/my/
    MainActivity.kt
    MyTeleDriveApp.kt
    data/
      TelegramClient.kt     # TDLib MTProto User API wrapper
      FileDatabase.kt       # Room DB singleton
      FileDao.kt            # Room DAO
      TeleFile.kt           # Room Entity (tele_files)
      AppPreferences.kt     # EncryptedSharedPreferences
      CryptoHelper.kt       # Chunked AES-256-GCM encryption
      FileUtils.kt          # Sizes, MIME types, SAF copy, MediaStore Downloads
    ui/
      theme/Theme.kt        # Telegram dark Material 3 palette
      login/                # LoginScreen + LoginViewModel
      home/                 # HomeScreen + HomeViewModel
      settings/             # SettingsScreen + SettingsViewModel
      components/           # FileItem + UploadProgressCard
    worker/
      UploadWorker.kt       # Foreground Service sequential upload queue + FloodWait
      BackupWorker.kt       # 15-min periodic SAF auto-backup worker
      NotificationHelper.kt # Upload/download notifications
    receiver/
      ShareActivity.kt      # ACTION_SEND / ACTION_SEND_MULTIPLE share receiver
```

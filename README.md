# ScrollGuard

A privacy-first, local-only Android digital wellbeing utility that monitors short-form video doom-scrolling (**Instagram Reels** and **YouTube Shorts**), tracks exact active screen time and swipe counts, and enforces configurable focus locks backed by an encrypted local database and user-triggered Google Drive backups.

---

## Key Features

- **On-Device Short-Form Feed Detection**: Uses a scoped `AccessibilityService` (`FeedDetector`) combined with `UsageStatsManager` reconciliation to separate Instagram Reels and YouTube Shorts time from general app usage (DMs, search, long-form videos) and count individual swiped videos with scroll-debounce logic.
- **Daily, Weekly & Per-Session Dashboard**: System-adaptive Light & Calm Slate Dark Material 3 interface (`Plus Jakarta Sans` + tabular `JetBrains Mono`) showing today's attention split, 7-day stacked bar charts, and detailed session logs.
- **Hybrid Lock Enforcement**:
  - **Reels / Shorts Only**: Navigates out of the short-form feed and presents a full-screen lock gate while keeping messages or regular videos accessible.
  - **Entire App**: Locks the full Instagram or YouTube app once daily or session thresholds are reached.
  - **Dual Unlock Policies**: Supports **PIN / Biometric unlock** (for bounded grace extensions) and **Strict Cooldown Mode** (no early bypass until the countdown finishes), plus PIN protection on rule edits.
- **Zero-Telemetry Encrypted Local Storage**:
  - **No `INTERNET` permission** in `AndroidManifest.xml` — the app cannot communicate over the network.
  - Local Room database encrypted at rest via **SQLCipher (AES-256)** with a random 256-bit database key wrapped by **Android Keystore (AES-256-GCM)**.
  - Guard PINs hashed with **PBKDF2WithHmacSHA256** (120,000 iterations + random salt) and defended against brute-force attempts via monotonic exponential lockouts.
- **Encrypted Google Drive Backup & Restore**:
  - Explicitly triggered via Android's Storage Access Framework (`CreateDocument` / `OpenDocument`), allowing you to save and restore `.sguard` archives directly in your personal **Google Drive** provider.
  - Archives are GZIP-compressed and encrypted with **PBKDF2WithHmacSHA256** (210,000 iterations) + **AES-256-GCM** with authenticated headers and bounded decompression limits.

---

## Supported Devices & Compatibility

**Does ScrollGuard work on every Android device?**  
**No — not identically on every device.** While built against standard Android APIs (`minSdk 24` / Android 7.0 through `targetSdk 36` / Android 16), real-world behavior depends on OEM background policies, Android form factor, and target app versions.

| Device / OS Category | Compatibility | Notes & Required Setup |
|---|---|---|
| **Redmi / Xiaomi / POCO (HyperOS & MIUI)** | **Primary Verified Target** (built & tuned for Redmi 13) | Requires unlocking **Allow restricted settings** (for sideloaded APKs), enabling **Autostart**, **Display pop-up windows while running in background**, and **Battery Saver → No restrictions**. |
| **Google Pixel / Stock Android (Android 10–16)** | **High** | Standard Accessibility, Usage Access, and Biometrics work smoothly. Sideloaded APKs on Android 13+ still require **Allow restricted settings** in App Info. |
| **Samsung Galaxy (One UI)** | **Moderate–High** | Add ScrollGuard to **Never auto sleeping apps** under *Battery → Background usage limits* so One UI does not suspend the Accessibility monitor. |
| **Oppo / Realme / OnePlus / Vivo (ColorOS / OxygenOS / FuntouchOS)** | **Moderate** | Aggressive background task killers require manually enabling **Allow background activity / Auto-launch** and locking ScrollGuard in Recent Apps. |
| **Android Go Edition / Wear OS / Android TV / HarmonyOS** | **Unsupported / Partial** | Android Go restricts `AccessibilityService` and `SYSTEM_ALERT_WINDOW`; non-phone form factors are unsupported. Devices without the Google Drive app save backups locally via SAF instead of Drive. |
| **Modded Instagram / YouTube Clients** | **Unsupported** | Detection is scoped strictly to official Play Store package IDs (`com.instagram.android` and `com.google.android.youtube`). |

---

## Risks, Limitations & Threat Model

Before installing, distributing, or relying on ScrollGuard for strict self-control, understand the following technical risks and limitations:

### 1. Lock Bypass Vectors (User-Space Android Limitations)
Because ScrollGuard runs as a standard user-installed app (not a Device Owner / MDM profile):
- **System Settings Access**: A determined user can open *Android Settings → Accessibility* to turn off ScrollGuard or *App Info → Force Stop / Uninstall* to end a lock.
  - *Mitigation*: Lock your phone's **Settings** app using built-in OEM App Lock (e.g., *Redmi Settings → Apps → App lock*) with a separate PIN/pattern.
- **Floating Windows & Split-Screen**: Multi-window / Picture-in-Picture modes on HyperOS, MIUI, or One UI can alter view bounds or keep another package focused while short-form video plays.
- **Pre-Reboot Clock Tampering**: While active sessions and grace windows rely on monotonic `SystemClock.elapsedRealtime()` (immune to clock edits while powered on), `BootReceiver` must reconcile active cooldowns against system epoch time after a phone restart. Keep **Automatic date & time** enabled.

### 2. Target App UI Changes
- Instagram and YouTube updates occasionally rename internal layout view IDs (e.g., `clips_viewer_view_pager`, `reel_recycler`). If an update changes those IDs, feed-specific detection may temporarily fall back to general app tracking until `FeedDetector.kt` is updated.

### 3. Cryptography & Backup Recovery Risks
- **Irrecoverable Backup Passphrases**: `.sguard` backups are encrypted locally with your chosen passphrase. There is **no cloud server, account recovery, or backdoor**. If you forget your backup passphrase, the archive cannot be decrypted.
- **Rooted Devices**: SQLCipher and Android Keystore protect data at rest against physical extraction and unencrypted ADB backups (`android:allowBackup="false"`), but a rooted device with live memory instrumentation can inspect decrypted in-memory state while the app is unlocked.

### 4. Accessibility Permission Sensitivity & Google Play Distribution
- `AccessibilityService` is a high-privilege Android API. ScrollGuard minimizes risk by restricting `android:packageNames` strictly to `com.instagram.android,com.google.android.youtube` and **omitting `INTERNET` permission completely**.
- **Google Play Policy Notice**: Google Play strictly regulates `AccessibilityService`, `PACKAGE_USAGE_STATS`, and `SYSTEM_ALERT_WINDOW`. ScrollGuard is designed for **open-source sideloading / personal builds via GitHub Releases**. Submitting to Google Play requires completing Play Console's prominent disclosure and Accessibility API review, and compliance is not guaranteed for digital wellbeing blockers.

---

## Additional Setup, Security & Release Notes

Things to keep in mind when using, building, or releasing this project:

1. **Sideloading on Android 13 / 14 / 15 / 16 (Redmi 13 HyperOS)**:
   - When installing an APK from GitHub Releases directly, Android blocks Accessibility access with *"Restricted setting"* by default.
   - Fix: Open **ScrollGuard → Vault → Open Redmi App Info** → tap the **3 dots (⋮)** in the top right (or scroll to the bottom) → **Allow restricted settings**, then enable **ScrollGuard Short-Form Monitor** in *Settings → Accessibility → Downloaded apps*.
2. **Database Schema Upgrades**:
   - `ScrollGuardDatabase` starts at `version = 1`. Before modifying any Room `@Entity` schema in future releases, add an explicit Room `Migration` or advise users to export an encrypted `.sguard` backup prior to updating.
3. **Never Commit Secrets or Keystores**:
   - Keep `*.jks`, `debug.keystore`, `.env`, and personal `.sguard` backups out of Git (`/.gitignore` already excludes `.env`, `debug.keystore`, and `local.properties`).
   - Do not expose personal upload keystores or passwords in GitHub Actions or public commits.
4. **Verifying Zero Network Access**:
   - Anyone can inspect `app/src/main/AndroidManifest.xml` or run Android Studio's APK Analyzer on a built release APK to verify `android.permission.INTERNET` is absent.

---

## Building from Source

### Prerequisites
- Android Studio (Koala / Ladybug or newer) or JDK 17+ with Android SDK (Compile SDK 36, Min SDK 24)
- No `.env` API keys or Firebase configuration files are required.

### Commands
```bash
# Run JVM unit tests (crypto, backup tamper detection, feed detection, limit evaluator)
./gradlew :app:testDebugUnitTest --tests com.example.SecurityAndBackupTest --tests com.example.MonitorLogicTest --tests com.example.ExampleUnitTest

# Build debug APK
./gradlew :app:assembleDebug
```

*(Note: If building inside an environment that provides a system `gradle` binary without the wrapper, run `gradle :app:assembleDebug`.)*

---

## Publishing a GitHub Release

1. Push the repository to GitHub (in AI Studio: **Settings menu → Push to GitHub**).
2. Generate a signed release APK (in AI Studio: **Settings menu → Generate APK**, or locally via `./gradlew :app:assembleRelease` with your own upload keystore).
3. Compute the APK checksum so users can verify downloads:
   ```bash
   sha256sum app-release.apk > app-release.apk.sha256
   ```
4. On GitHub, go to **Releases → Draft a new release**, create tag `v1.0.0`, attach the signed `.apk` and `.sha256` file, and include the **Redmi 13 / Android 14+ "Allow restricted settings"** setup note in the release description.

---

## License

This project is open source and licensed under the **MIT License** — see the [LICENSE](LICENSE) file for details.

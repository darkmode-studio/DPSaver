# DP Saver

Offline, non-root Android utility (Kotlin + Jetpack Compose) that automatically captures and deduplicates incoming WhatsApp & WhatsApp Business profile avatars via `NotificationListenerService`, with a built-in DP Enhancer and optional SAF Status Saver.

## Features
- **Zero-Root & Play-Safe**: Uses Android's `NotificationListenerService` (`com.whatsapp`, `com.whatsapp.w4b`), skipping `FLAG_GROUP_SUMMARY` notifications.
- **100% Offline**: No `INTERNET` permission. Avatars are saved locally to `Pictures/DP Saver` via `MediaStore`.
- **SHA-256 Deduplication**: Repeated messages from the same contact do not create duplicate files; updated DPs are saved automatically.
- **DP Enhancer**: Progressive 2x/3x/4x upscaling, de-blocking denoise, unsharp crispness, contrast tuning, circle/square crop, 1-tap share, and Sharp Studio (`UpscaleStudio`) handoff.
- **Status Saver (SAF)**: Optional `ACTION_OPEN_DOCUMENT_TREE` reader for WhatsApp's `.Statuses` folder.

## CI Builds
Pushing to `main` builds signed `arm64-v8a` Debug and Release APKs via GitHub Actions and publishes them to the `ci-latest` release. Configure `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` in repository secrets for persistent release signing.

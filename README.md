# ETA Recovery & Security

A lightweight Android utility focused on **safe archive inspection and recovery workflows**.

## MVP scope
- Select a ZIP archive through Android's Storage Access Framework.
- Inspect its entries and sizes.
- Test archive integrity by reading every entry.
- Extract into a user-selected folder without overwriting existing files.
- Keep operations local; no account, network, root, or broad storage permission required.

## Important limitation
This app does not claim to recover permanently deleted data from Android internal storage. Modern Android encryption and storage behavior generally prevent ordinary apps from retrieving deleted file contents. It can inspect archives and files the user still has access to, and help locate accessible copies.

## Build
Open this project in Android Studio with JDK 17 and Android SDK Platform 35, or use the included GitHub Actions workflow to build a debug APK.

Package: `com.eta.recovery`
Minimum Android: 8.0 (API 26)
Target Android: 15 (API 35)

## Status
Early MVP scaffold. Encryption features are intentionally deferred until archive inspection and safe extraction are stable.

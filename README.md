# Khutru

A free, open-source family cashbook for Android, built for Nepal.

Khutru (from *khutruke*, the clay piggy bank) tracks multiple accounts, transfers, balance corrections, split entries, budgets, loans (with optional interest and EMI), credit cards, SSF/CIT funds and cooperative savings. It supports the Bikram Sambat calendar and the Nepali fiscal year, reads bank SMS alerts, and offers strong reports with PDF, CSV and Excel export.

- Works fully offline; the data lives on your phone.
- Optional sync and sharing through **your own** free Supabase project. Accounts are private unless you share them.
- No ads, no tracking.

Status: early development. See `docs/spec.md`.

## Download

**[Download Khutru for Android (latest version)](https://github.com/aasutossh/Khutru/releases/latest/download/khutru.apk)**

Android 8 or newer. The link always gets the newest release; see [all releases](https://github.com/aasutossh/Khutru/releases) for what changed.

1. Open the downloaded `khutru.apk`. If Android asks, allow your browser or Files app to install apps.
2. Install it once. After that Khutru updates itself: when a new version is out, Home shows it and one tap installs it.
   The first update asks you to allow installs from Khutru.

To check a download, compare its SHA-256 with the `sha256:` line in that release's notes.

## Build

Requires JDK 21 and the Android SDK (platform 37.2).

```
./gradlew :app:assembleDebug
```

## Licence

GPL-3.0. See `LICENSE`.

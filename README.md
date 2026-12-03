# Khutru

A free, open-source family cashbook for Android, built for Nepal.

Khutru (from *khutruke*, the clay piggy bank) tracks multiple accounts, transfers, balance corrections, split entries, budgets, loans (with optional interest and EMI), credit cards, SSF/CIT funds and cooperative savings. It supports the Bikram Sambat calendar and the Nepali fiscal year, reads bank SMS alerts, and offers strong reports with PDF, CSV and Excel export.

- Works fully offline; the data lives on your phone.
- Optional sync and sharing through **your own** free Supabase project. Accounts are private unless you share them.
- No ads, no tracking.

Status: early development. See `docs/spec.md`.

## Build

Requires JDK 21 and the Android SDK (platform 37.2).

```
./gradlew :app:assembleDebug
```

## Licence

GPL-3.0. See `LICENSE`.

# Khutru

A free, open-source family cashbook for Android, made for Nepal.

*Khutru* comes from *khutruke*, the clay piggy bank. Track what comes in and goes out, for yourself or the whole family:
bank SMS fill in entries for you, dates follow the Bikram Sambat calendar, and the year runs Shrawan to Asar.

- **Works offline.** Your data lives on your phone. No account needed.
- **Private.** No ads, no tracking. Sync is optional and goes to **your own** free Supabase project, not ours.
- **In English and Nepali**, with Devanagari digits if you like.

**[⬇ Download Khutru for Android (latest version)](https://github.com/aasutossh/Khutru/releases/latest/download/khutru.apk)**

Status: early development. Expect rough edges; back up your data (More → Backup & restore).

## Contents

- [Install](#install)
- [What it does](#what-it-does)
- [First steps](#first-steps)
- [Use it with your family (sync)](#use-it-with-your-family-sync)
- [Moving from Cashew](#moving-from-cashew)
- [Your data](#your-data)
- [Build it yourself](#build-it-yourself)
- [Licence](#licence)

## Install

Needs Android 8 or newer.

1. On your phone, open the **[download link](https://github.com/aasutossh/Khutru/releases/latest/download/khutru.apk)**.
   It always gets the newest version.
2. Open the downloaded `khutru.apk`. Android may say it can't install apps from this source: tap **Settings**, allow
   your browser (or Files app), go back and tap **Install**.
3. Open Khutru and pick how to start (see [First steps](#first-steps)).

**Updates install themselves.** When a new version is out, Home shows *"Khutru 0.x is ready"*: tap **Update**. The
first time, Android asks you to allow installs from Khutru; after that it is one tap. You can also check in
**More → App updates**. Updating never touches your entries.

Khutru is not on the Play Store. Each [release](https://github.com/aasutossh/Khutru/releases) lists what changed and the
file's SHA-256, if you want to check your download.

## What it does

**Everyday**
- Accounts: cash, bank, eSewa, Khalti, credit cards, cooperative savings, SSF and CIT funds.
- Expenses, income, transfers between accounts, split entries, balance corrections.
- Categories, tags for trips and events, and who in the family spent it.
- Quick entries for things you add often, and auto-categorise rules (*"Bhatbhateni" → Groceries*).
- Receipts: scan with the camera and keep them with the entry.

**Less typing**
- Reads bank SMS alerts and eSewa / Khalti payment notifications, and suggests entries. You confirm each one; nothing
  is added on its own. Teach it your bank's message format in **More → Bank SMS**.
- A home-screen widget and a quick-settings tile to add an entry from anywhere.
- An optional daily reminder.

**Planning**
- Budgets (monthly, yearly, or for Dashain and Tihar), savings goals, bills and subscriptions with due dates.
- Salary and tax: payday, SSF, CIT and income tax.
- Loans and EMIs (with interest), money lent or borrowed, and *Owed to me* for bills you paid for others.
- A forecast of the money left after upcoming bills.

**Reports**
- Spending by category, person, tag and account; month and fiscal-year views; a year in review with a money-flow chart.
- Export to PDF, CSV and Excel.

## First steps

On first launch Khutru asks how you want to start:

| You are… | Tap | What happens |
|---|---|---|
| New to all this | **Set up in a minute** | Pick your accounts and starting balances, optionally let it read bank SMS. |
| Coming from Cashew | **I use Cashew** | Import your Cashew backup (see [below](#moving-from-cashew)). |
| Invited by family | **Join my family** | Open the link or scan the QR code they sent you. |
| Using Khutru on a new phone | **I already use Khutru** | Sign in and your synced data comes back. |
| Just curious | **Just look around** | Loads a made-up household to try things. Remove it later in More → Sample data. |

Then add entries with the **+** button. Everything else is in the **More** tab, and its search box finds any setting.
Switch off features you don't use in **More → Features**.

## Use it with your family (sync)

Sync is optional. It keeps several phones in step and lets family members share chosen accounts.

Khutru has no server of its own: one person in the family (usually whoever is most comfortable with computers) creates a
**free Supabase project** and connects the app to it. It takes about 10 minutes and needs no credit card.
Follow **[docs/supabase-setup.md](docs/supabase-setup.md)**. In short:

1. Create a Supabase project, run [`supabase/schema.sql`](supabase/schema.sql) in its SQL editor, and turn on email
   sign-in.
2. In Khutru, **More → Sync**: paste the project URL and publishable key, then sign in with the code sent to your email.
3. **More → Family → Create and invite**: each person gets their own one-time link or QR code. They tap it, sign in,
   and tap **Join**.
4. Joining shares nothing by itself. Choose which accounts each person can **view** or **edit** under
   **More → Family → Share your accounts**. Budgets and savings goals stay private to whoever made them.

Never put Supabase's `service_role` or secret key (`sb_secret_…`) into the app; it refuses them. The URL and
publishable key are safe to share with your family.

## Moving from Cashew

1. In Cashew: **Settings → Backup → Export data file**. Save the `.sql` file to your phone.
2. In Khutru: **More → Import from Cashew** (or **I use Cashew** on first launch) and choose that file.
3. Check the preview and tap **Import**. Khutru compares the balances with Cashew's afterwards.

Accounts with the same name and currency are merged. Importing the same file again skips entries already imported, and
**Undo a Cashew import** removes everything that came from Cashew.

## Your data

- Everything is stored on your phone. Without sync, nothing leaves it.
- **More → Backup & restore** saves everything to one file (you can protect it with a password) and restores it on any
  phone. Keep a backup somewhere other than the phone.
- **More → Security**: app lock with fingerprint or PIN, and hiding the app's contents in the recent-apps screen. The
  eye icon on Home hides amounts when someone is looking over your shoulder.
- With sync on, your data is in your own Supabase project, protected by sign-in and row-level security rules: family
  members see only the accounts you share with them.

## Build it yourself

Needs JDK 21 and the Android SDK (platform 37).

```sh
./gradlew :app:assembleDebug        # debug build: app/build/outputs/apk/debug/
./gradlew testDebugUnitTest         # unit tests
```

Project layout: `core/` is plain Kotlin (money, dates, SMS parsing, importers), `app/` is the Android app (Room,
Jetpack Compose UI, sync), `supabase/` holds the database schema and the join-link function, `docs/` the spec and
guides.

**Release builds.** These optional, git-ignored files in `private/` change what a release build does:

| File | Purpose |
|---|---|
| `private/release.properties` | Signing: `storeFile`, `storePassword`, `keyAlias`, `keyPassword`. Without it the release build is unsigned. |
| `private/google.properties` | Sign in with Google: `projectUrl` (your Supabase URL) and `webClientId` (your Google OAuth web client). Without it there is no Google button; email codes still work. |

```sh
./gradlew :app:assembleRelease
```

**In-app updates** come from this repository's latest GitHub release. A fork points them at its own repository with
`-PupdateRepo=owner/repo` (or turns them off with `-PupdateRepo=`). Phones only accept an update signed with the same
key as the installed app. To publish a release, build it and run `scripts/release.sh "what changed"`.

## Licence

GPL-3.0. See [LICENSE](LICENSE).

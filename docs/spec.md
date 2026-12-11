# Khutru: Product and Technical Spec (v1)

Khutru (short for *khutruke*, the clay piggy bank) is a free, open-source, Android-only cashbook for families in Nepal.
Research and the decisions behind this spec: `docs/research-2026-12-03.md`.

## 1. Principles
- **Offline first.** The Room database on the phone is the main copy of the data, and the app is fully usable with no backend.
- **Free.** The only cloud service is Supabase on its free tier, and it is optional. Anyone can bring their own Supabase project.
- **Private by default.** An account is visible only to its owner and the people it is explicitly shared with.
- **Correct money.** Amounts are `Long` in minor units (paisa). Balances are always derived from the ledger. Floats are never used for money.
- **Licence:** GPL-3.0.

## 2. Platform and stack
| Area | Choice |
|---|---|
| Language / UI | Kotlin, Jetpack Compose, Material 3 |
| Themes | Light, Dark, System; Dynamic colour (Material You); a custom seed colour picker; AMOLED black option |
| Database | Room (SQLite) |
| Background work | WorkManager (sync, recurring "due" items, reminders, SMS backfill) |
| Dependency injection | Manual (an `AppContainer`), to keep the build simple |
| Backend (optional) | Supabase: Auth (email OTP, optional Google), Postgres with row-level security, Storage for receipts |
| Charts | Drawn in Compose Canvas, no chart library |
| Export | PDF (Android `PdfDocument`), CSV, XLSX (a hand-written minimal SpreadsheetML zip, no Apache POI), PNG of a chart, JSON (full backup) |
| Distribution | GitHub Releases + Obtainium |
| Min / target SDK | minSdk 26 (Android 8), target/compile 37 |
| Network | IPv4 only during builds (`-Djava.net.preferIPv4Stack=true`) |

Modules:
- `:core`: pure Kotlin/JVM, no Android dependencies, unit-tested. Holds money and currency formatting, the BS calendar, fiscal year, loan/EMI maths, recurrence, the SMS parser, transfer/duplicate matching, report calculations, and Cashew import mapping.
- `:app`: the Android app. Holds Room, the UI, WorkManager jobs, the SMS receiver, Supabase sync, image compression and exporters.

## 3. Domain model
All IDs are UUID strings generated on the phone. Every synced table has `created_at`, `updated_at`, `created_by`, `updated_by` and `deleted` (soft delete).

- **User**: `id, display_name, email`.
- **Family**: `id, name, owner_id`, plus **FamilyMember** `(family_id, user_id, role: owner|member)`. Joining a family grants **no** account access.
- **Account**: `id, owner_id, name, kind, icon, color, currency, opening_balance, locked, archived, sort, institution, notes`.
  - `kind`: `NORMAL | CREDIT_CARD | LOAN`.
  - Credit-card fields: `credit_limit, statement_day, due_day`.
  - `locked = true` means the balance counts toward net worth but is excluded from "available to spend". Used for cooperative share capital, compulsory savings, fixed and recurring deposits, and SSF/CIT/EPF.
  - `institution`: free text plus a preset list (banks, eSewa, Khalti, IME Pay, cooperatives, SSF, CIT, EPF). Used to match SMS to the right account.
  - `subtype` (icon preset only): cash, bank, wallet, cooperative, retirement fund (SSF/CIT/EPF), fixed deposit, other.
- **AccountShare**: `(account_id, user_id, role: editor|viewer)`. RLS: a row is visible only if the user owns the account or has a share in it.
- **Category**: `id, owner_id, parent_id (null = top level), name, type: EXPENSE|INCOME, icon, color, sort, archived`. Subcategories are one level deep.
- **Txn** (header): `id, type: EXPENSE|INCOME|TRANSFER|ADJUSTMENT, account_id, to_account_id (transfer), amount, to_amount (cross-currency transfer), date (epoch ms, AD), title, payee_id, note, status: POSTED|DUE|SKIPPED, cleared, recurring_id, loan_id, source: MANUAL|SMS|NOTIFICATION|IMPORT|RECURRING, source_ref, fx_rate_to_home`.
- **TxnLine** (splits): `id, txn_id, category_id, amount, note`. The lines sum to the header amount. A transaction that is not split has exactly one line.
- **Tag** and **TxnTag**: the many-to-many link between transactions and tags.
- **Payee**: `id, name, default_category_id`.
- **Attachment**: `id, txn_id, local_path, remote_path, bytes, width, height`.
- **Budget**: `id, owner_id, name, period: MONTH|FISCAL_YEAR|CUSTOM|EVENT, start, end, amount, rollover, account_ids, category_ids, tag_ids`, plus **BudgetLimit** `(budget_id, category_id, amount)`. Festival budgets use a yearly BS date repeat.
- **RecurringRule**: `id, template (Txn + lines JSON), freq: DAILY|WEEKLY|MONTHLY|YEARLY|CUSTOM_DAYS, interval, anchor_date, calendar: AD|BS, end_date, remind_days_before`. The worker produces `status=DUE` transactions that are **never auto-posted**: the user picks Post, Skip or Edit.
- **Template**: a saved transaction for one-tap entry.
- **Rule** (rules engine): `id, priority, conditions JSON (text contains, regex, amount range, account, sender), actions JSON (set category, payee, tags, account, title; mark as transfer; ignore)`.
- **Loan**: `id, account_id (a LOAN-kind account), direction: LENT|BORROWED, counterparty, principal, start_date, interest_type: NONE|FLAT|REDUCING, annual_rate_bp, compounding: MONTHLY|QUARTERLY|YEARLY, tenure_months, emi_amount (optional, allowed at 0%), first_due_date, linked_account_id`.
  - A payment is a transaction with lines: principal (a transfer into or out of the loan account) and interest (an expense or income category).
- **RentLedger**: built from Loan-like "receivable/payable" records plus recurring entries. Not a separate table in v1: it uses a Payee + recurring rule + a "rent" tag report.
- **FxRate**: `(date, from, to, rate)`, entered by hand (Nepal Rastra Bank fetch to come later).
- **SmsPattern**: loaded from a bundled `sms_patterns.json` plus a user override file. Each pattern has a sender ID regex, a body regex with named groups (`amount`, `type`, `balance`, `ref`, `merchant`) and an account hint.
- **InboxItem**: a parsed SMS or notification awaiting review, with `raw, parsed JSON, suggested txn, status`.
- **AuditLog**: `entity, entity_id, user_id, at, before JSON, after JSON`.

## 4. Key behaviours
- **Balance** = opening balance + the sum of posted transactions. `DUE` and `SKIPPED` transactions are excluded. The current balance and the cleared balance are both shown.
- **Balance correction** creates an `ADJUSTMENT` transaction for the difference. Reports keep it out of income and expense.
- **Transfers.** Cross-currency transfers keep both amounts. A bank→wallet top-up detected from an SMS plus a notification (same amount, within 10 minutes) is merged into a transfer.
- **Duplicate detection** matches on the same amount, an account match and time within 10 minutes; the review inbox flags it.
- **Credit card**: available = limit − amount owed. The app warns when an expense would exceed the limit. Statement and due reminders.
- **Loans**:
  - Reducing-balance EMI: `P·r(1+r)^n/((1+r)^n−1)`.
  - Flat: `(P + P·R·T)/n`.
  - Zero interest: `P/n`, or an EMI the user enters.
  - The schedule recalculates after a prepayment, with a choice between shortening the tenure or lowering the EMI.
- **SSF / CIT / EPF**: locked accounts. Each salary template chooses whether the employer share is *included in gross* or *on top of gross*. A salary split template sends the gross salary to income and the deduction lines (SSF employee + employer, CIT) as transfers into the locked accounts. Yearly interest is posted as income.
- **Currencies**: each currency defines its grouping (`LAKH` for NPR/INR/PKR/BDT/LKR, `THOUSAND` otherwise), symbol and decimals. The home currency is NPR. Reports convert flows at the rate on the transaction date and balances at the rate on the report date. Missing rates are flagged, never assumed to be 1.
- **Calendar**: dates are stored in AD and displayed in BS or AD (a setting), and the date picker supports both. Optional Devanagari digits.
  - The fiscal year starts 1 Shrawan.
  - "Month" buckets follow the chosen calendar.
- **SMS and notifications**: a `RECEIVE_SMS` receiver, a `READ_SMS` backfill, and a `NotificationListenerService` for eSewa, Khalti and IME Pay. Parsed items are either auto-posted or sent to the inbox (setting per pattern). The notification listener also verifies the posting app's **signing certificate** (PackageManager) against a pinned digest for eSewa/Khalti/IME Pay, in addition to the exact, case-sensitive package-name allowlist. SMS from plain phone numbers never auto-post. Guided setup covers "Allow restricted settings" and battery optimisation.
- **Privacy mode** blurs amounts; triggered from a toggle or by shaking the phone. Biometric app lock.
- **Receipts**:
  - Capture with the camera or gallery, followed by a **mandatory crop**.
  - Then convert to grayscale, scale the longest side to 800 px, and save as WebP at quality ~40. **Target ≤ 30 KB**: the quality is lowered step by step until it fits.
  - Upload to the Supabase Storage bucket `receipts/{account_id}/{txn_id}.webp`, using the same RLS rules as the account.
- **Cashew import**: reads the `.sql` backup (a SQLite drift database) or a CSV; preview, then import, then balance check; safe to run more than once.
- **Export** of every report: PDF, CSV, XLSX, PNG (chart), plus a JSON full backup and restore.

## 5. Reports (v1)
Every report has a range picker (presets + custom, in BS or AD), compare-to-previous-period and same-period-last-year options, filters (accounts, categories, tags, payees, members) and export.
1. **Cashbook / daybook**: transaction list with a running balance (per account or all).
2. **Income vs expense**: bars per period plus a net line, with the savings rate.
3. **Category breakdown**: donut with drill-down from category to subcategory to transactions.
4. **Category trend**: stacked bars over periods, with the average per category.
5. **Budget vs actual**: month, year to date and fiscal year, with variance and safe-to-spend per day.
6. **Net worth**: assets − liabilities over time, with locked assets shown separately.
7. **Account balance history**, plus a balance sheet at any date.
8. **Cash-flow forecast**: projected balances from recurring rules and the EMI schedule.
9. **Loans**: outstanding balance, schedule, principal vs interest, interest to date, by counterparty.
10. **Payees and tags**: rankings and totals (events, festivals, rent).
11. **Money flow (Sankey)**: income → category groups → savings.
12. **Calendar heatmap**: daily spending.
13. **Members**: spending by `created_by`, in shared accounts only.
14. **Fiscal-year summary**: year in review.
15. **Data quality**: uncategorised entries, possible duplicates, missing FX rates, overdue DUE items.

Custom report builder: group by (category/payee/account/tag/member/period) × measure (expense/income/net/count) × chart (table/bar/line/area/donut); saveable and pinnable to the home screen.

Calculation rules: see the research doc, "Calculation rules".

## 6. Sync (when a backend is configured)
- Supabase tables mirror Room. Schema and RLS live in `supabase/schema.sql`.
- Push: upload rows with `dirty = 1` (upsert). Pull: download rows with `updated_at > last_pull` for each table. Last write wins per row, using the server's `updated_at`.
- Setup: paste the project URL + publishable key, or scan the owner's QR code.
- A GitHub Actions keep-alive ping workflow is included as a template.

## 7. Delivery phases
1. Core logic (`:core`) with tests; app shell, themes, Room schema, accounts, transactions (incl. splits, transfers, adjustments), categories, BS calendar.
2. Reports + export.
3. Budgets, recurring/due, templates, loans (incl. SSF/CIT salary template), credit cards.
4. SMS/notification parsing, rules engine, inbox, duplicate/transfer matching.
5. Supabase auth + sync + sharing + receipts in Storage.
6. Cashew import, backup/restore, privacy mode, app lock, widget.

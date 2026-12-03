# Setting up your own Supabase project for Khutru

Khutru works offline without a server. You only need this if you want sync across phones and sharing accounts with family.
It uses Supabase's **free plan**. No credit card is needed.

## 1. Create the project (about 3 minutes)
1. Sign up at https://supabase.com (GitHub or email).
2. Click **New project**.
   - **Name:** anything, e.g. `khutru-family`.
   - **Database password:** generate a strong one and store it in your password manager. The app never needs it.
   - **Region:** the region closest to Nepal, i.e. **Mumbai (ap-south-1)** or **Singapore**.
   - **Plan:** Free.
3. Wait about a minute while it provisions.

## 2. Create the tables and security rules
1. In the left sidebar, open **SQL Editor** → **New query**.
2. Open `supabase/schema.sql` from this repository, copy the whole file, and paste it in.
3. Click **Run**. You should see "Success. No rows returned". Notices about objects that already exist are normal.
   - Running it again later (after app updates) is safe.

This creates:
- the tables;
- the private-by-default access rules;
- the `receipts` storage bucket, limited to 80 KB WebP images;
- the server-side edit history.

## 3. Turn on email login
1. Go to **Authentication** → **Sign In / Providers** → **Email**: make sure it is enabled.
2. Under **Authentication → Email Templates → Magic Link**, make sure the template includes `{{ .Token }}`, so the email contains a 6-digit code the app can use.
3. Optional: **Google sign-in** needs a Google Cloud OAuth client. You can skip it, because email codes are enough.

The built-in email sender on the free plan sends only a few emails per hour. That is fine for a family. If it ever limits you, add a free SMTP service under **Authentication → SMTP Settings**.

## 4. Get the two values the app needs
**Project Settings** → **API** (or the **Connect** button):
- **Project URL**, like `https://abcdefgh.supabase.co`
- **anon / publishable key**, a long string starting with `eyJ...` or `sb_publishable_...`

These two are safe to share with your family. They are designed to be public. Your data is protected by login plus the security rules.
**Never** put the `service_role` / secret key into the app or share it.

## 5. Connect the app
1. Khutru → **Settings → Server → Connect**.
2. Paste the URL and the key, or scan the QR code from a phone that is already connected.
3. Sign in with your email and type the 6-digit code.
4. Choose whether to **upload this phone's data** to the server or **start fresh**.

## 6. Invite family
1. **Settings → Family → Create family**. You get an invite QR code or code.
2. A family member installs the app, scans your **setup QR** (step 5), signs in, and enters the **invite code**.
3. Joining shows them **nothing of yours**. Share each account explicitly via **Account → Share** (Viewer or Editor).

## 7. Keep the free project awake (optional)
A free project pauses after **about 7 days without any activity**. Opening the app regularly keeps it awake.
For extra safety, copy `.github/workflows/keepalive.yml` from this repository into your own GitHub fork and add two repository secrets, `SUPABASE_URL` and `SUPABASE_ANON_KEY`, plus a repository variable `KEEPALIVE_ENABLED = true`.

The workflow pings the project every 3 days. If it does get paused, open the Supabase dashboard and click **Restore**. No data is lost.

## Free plan limits (approximate; check supabase.com/pricing)
| Resource | Limit | What it means for Khutru |
|---|---|---|
| Database | 500 MB | Hundreds of thousands of transactions |
| File storage | 1 GB | About 40,000+ receipts at roughly 25 KB each |
| Monthly active users | 50,000 | Far more than a family needs |
| Projects | 2 active | One is enough |

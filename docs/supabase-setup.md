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
2. Open `supabase/schema.sql` from this repository, copy the whole file, and paste it in. Run it again after every app update that says so: the app reads table shapes through a function it creates.
3. Click **Run**. You should see "Success. No rows returned". Notices about objects that already exist are normal.
   - Running it again later (after app updates) is safe.

This creates:
- the tables;
- the private-by-default access rules;
- the `receipts` storage bucket, limited to 80 KB WebP images;
- the server-side edit history.

## 3. Turn on email login
1. Go to **Authentication** → **Sign In / Providers** → **Email**: make sure it is enabled.
2. Set up your own email sender (SMTP, see below the list), then under **Authentication → Emails → Templates**, make sure these two templates include `{{ .Token }}`, so the email contains a 6-digit code the app can use:
   - **Magic link or OTP**: signing in with an email.
   - **Change email address**: a family member who joined without an email adds one later.
3. Under **Authentication → Sign In / Providers**, turn on **Allow anonymous sign-ins**. This lets family members join with your invite and no email. The security rules from step 2 keep such accounts from writing anything until they have joined your family with an invite code, and they can never start a family themselves.
4. Optional: **Google sign-in** needs a Google Cloud OAuth client. You can skip it, because email codes are enough.

The built-in email sender only mails people on your Supabase team, about 2 emails an hour, and the templates stay locked until you set up your own sender. So set up custom SMTP first (**Authentication → Emails → SMTP Settings**). A Gmail account works: turn on 2-Step Verification, create an app password (16 letters, no spaces), and use host `smtp.gmail.com`, port `465`.

## 4. Get the two values the app needs
**Project Settings** → **API Keys** (or the **Connect** button):
- **Project URL**, like `https://abcdefgh.supabase.co`
- **Publishable key**, starting with `sb_publishable_...`

The legacy `anon` key (starting with `eyJ...`) still works, but Supabase turns legacy keys off in early 2027. If your phone uses it, **More → Sync** shows **Update your project key**: paste the publishable key there. Family members get the new key by opening a fresh invite from you.

These two are safe to share with your family. They are designed to be public. Your data is protected by login plus the security rules.
**Never** put the `service_role` key or a secret key (`sb_secret_...`) into the app or share it. The app refuses them.

## 5. Connect the app (you, the family's owner)
1. Khutru → **More → Sync**.
2. Paste the URL and the key, then tap **Connect**.
3. Sign in with your email and type the 6-digit code. Your phone's data uploads.

## 6. Invite family
1. **More → Family**: type a family name and tap **Create and invite**. Later, tap **Invite** next to the family.
2. Type the person's name and, ideally, their email. Each invite is a one-time link meant for that one person, shown as a **QR code** with a **Send the link** button.
   - **In person:** they install Khutru and scan the QR code with their camera (or **Join my family → Scan their QR code**).
   - **Far away:** send the link on Viber or WhatsApp; they tap it.
3. Khutru opens on the join page. They sign in with **Google** or with a **6-digit email code**, then tap **Join**.
   - An invite with an email only works for someone signed in with that email.
   - An invite without an email also offers **Join without an account**. Until they add an email (**More → Sync**) the app keeps reminding them: without one, losing the phone means losing entries in their own accounts.
   - A used link can't be used by anyone else. A new phone of the same person can open it again.
4. Joining shows them **nothing of yours**. Share each account in **More → Family → Share your accounts** (View or Edit). In a shared account, their entries use your categories: the app swaps theirs for your category with the same name.
5. Sample data and **Owed to me** stay on the phone that made them: they are never uploaded.

Google sign-in only works in builds made for your project: the released APK signs in with Google only on the maintainer's project. On your own project, use email codes, or build the app yourself with your Google client (see the README).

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

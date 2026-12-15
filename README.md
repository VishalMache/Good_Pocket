# GoPo

**A calm money app for Android that tells you one number: what you can still spend today.**

GoPo is for people in India who live on a monthly allowance, a salary or irregular income and want to know "am I okay?" without keeping a spreadsheet. It notices payments from UPI and bank notifications, sets rent and bills aside, shows what a purchase would do before you make it, lets you scan and pay, and splits costs with friends in shared groups.

Your money records stay on your phone. The internet is used only for features that need other people (split groups, live status, the companion), and only after you sign in.

> Package `com.runway.app` · Version **0.28.0** (code 32) · Android 8.0+ (API 26) · Kotlin, Jetpack Compose, Room, Supabase
>
> **Status: beta.** It is usable and tested by hand, but it is not ready for a public launch. See [Known limits](#known-limits) and [Before a public release](#before-a-public-release).

---

## Contents

- [What it does](#what-it-does)
- [How the daily number works](#how-the-daily-number-works)
- [Looking ahead: afford, forecast, bills](#looking-ahead-afford-forecast-bills)
- [Automatic tracking](#automatic-tracking)
- [Scan and pay](#scan-and-pay)
- [Split groups](#split-groups)
- [Accounts and online features](#accounts-and-online-features)
- [The home-screen widget](#the-home-screen-widget)
- [Design and motion](#design-and-motion)
- [Privacy](#privacy)
- [Architecture](#architecture)
- [Project layout](#project-layout)
- [Build and run](#build-and-run)
- [Backend setup (Supabase)](#backend-setup-supabase)
- [Tests](#tests)
- [Known limits](#known-limits)
- [Before a public release](#before-a-public-release)
- [Contributing](#contributing)

---

## What it does

### Know where you stand
- **Daily number.** The money you can spend today after essentials, savings and reserves are set aside. It is the hero of the home screen: a card with the amount left, how much of today's limit it is, and a ring of ticks that lights up to show the share remaining.
- **Last 7 days.** A smooth line of daily spending against your daily limit. Tap a day, or slide a finger along the line, to see that day's total, how far under or over the limit it was, and its spends.
- **This month by category.** A ring chart with the month's total in the middle and one row per category. Tap a row to pick it out.
- **Leftover jar.** Unspent daily money can be collected instead of raising later days. It is shown as ten coins towards a goal (or a day's limit each, with no goal). Coins you have collected drop into place, and dashed ones show what tonight's leftover would add. You can put the money back into spending at any time.
- **Two modes.** *Fixed payday*: a cycle that ends when your money arrives. *Runway*: for people with no fixed payday, showing how many days money lasts at the recent pace.
- **Essentials.** Rent, subscriptions and bills are reserved up front, so the daily number is honest. Repeating payments are spotted and offered as essentials. A monthly essential can have a **due day**.
- **Goals and savings.** A saving goal that grows when you spend under the limit, plus sinking funds (money set aside gradually towards a date).
- **Wishlist.** Add something you want; GoPo reminds you after a waiting period and shows the price as days of spending.
- **Weekly review and check-in.** A 60-second look at where the money went, and a two-number weekly check that keeps the limit accurate.
- **Payday detection.** Money that looks like the start of a new cycle is flagged for you to confirm. GoPo never starts a cycle on its own.

### Record without friction
- **One Add screen.** One field takes an amount, or words typed or spoken: `40 chai cash`, `lent 500 to Rahul`. It fills in type, category, wallet, person and note as you go. Several entries (`40 chai, 60 auto`) are checked and saved together. A mic button starts voice entry.
- **Activity.** A list or a month calendar of spending and money in.
- **Bank statement import.** Bring in rows from a statement file.
- **Lending ledger.** Money you lent, repayments, and how quickly each friend usually pays back.

---

## How the daily number works

All money rules live in the plain Kotlin module [`core`](core), which has no Android code and is unit tested. Money is stored as whole paise (`Long`).

1. Start from the money you have in bank and cash.
2. Set aside essentials still to be paid this cycle, an emergency reserve, saved money, debts and goal funds. What is left is **free to spend**.
3. Divide it by the days remaining in the cycle. That is today's number.
4. Spend less and the extra either spreads over later days or is saved, depending on your choice. Spend more and tomorrow's number shrinks.

In runway mode, step 3 becomes "how many days will this last at my recent daily average". For the first few days of a cycle an optional guard keeps the limit 20% lower.

---

## Looking ahead: afford, forecast, bills

Added in 0.20.0.

- **Can I afford this?** Type an amount (or tap ₹100 to ₹5000) and GoPo shows what it would do before you spend it: whether it fits today's limit, how much it would eat into money kept for bills and reserve, and how much lower tomorrow's limit becomes. "Spend it" opens the Add screen with the amount filled in. It is reachable from the home screen and from the widget.
- **Month-end forecast.** "If you keep this pace" shows what is left on payday if recent spending (not counting bills) continues, or the day it runs out and by how many days.
- **Bill-due warnings.** A monthly essential with a due day produces a prompt when it is due within 2 days ("I've paid it" records it) and a warning when bills due this week are more than the money in hand. A daily reminder notification covers bills due soon.

---

## Automatic tracking

- **Reads payment notifications** from UPI and banking apps, ignores everything else, and de-duplicates the same payment reported by several apps (by reference number, or the same amount from different sources within a few minutes). New payments go to a short "to confirm" list, one tap each.
- **Tracking health.** The Tracking screen shows the **last payment noticed**. If you keep typing in spends but no payment has been noticed for three days or more, Home warns that alerts may be blocked, because the daily number could then look safer than it is.
- **Honest disclosure.** The Tracking screen lists what is read, what stays on the phone and what leaves it.
- Notification access has to be switched on once in Android settings.

---

## Scan and pay

- A scan button sits in the middle of the tab bar. The scanner uses Google ML Kit from Play services: it zooms in on small codes, focuses on tap, has a torch, and can read a QR from a photo.
- GoPo shows the cost in days of spending and when money would run out, then opens the UPI app you used last, straight to the payment. When you return it asks whether it went through.
- **Matching a scan to a payment.** If a debit notification arrives, GoPo matches it to your scan by amount **and** payee (UPI ID, or a shared word in the name). If exactly one payment fits it is settled automatically. If several fit, GoPo asks **"Which payment was it?"** instead of guessing. A payment claimed once cannot be claimed again.
- GoPo cannot pay for you: only NPCI-approved UPI apps can take a UPI PIN, so the payment always finishes in your UPI app.

---

## Split groups

Shared through Supabase, so every friend sees the same bills on their own phone.

**Groups**
- Create a group, share its invite code (for example on WhatsApp), and friends join with it. People who haven't joined can be added by name and phone and claimed later.
- **Groups and Friends views.** Groups shows who owes whom on each row and tucks settled groups away. Friends adds up what you and each friend owe across every group you share, with a bar that points right when they owe you and left when you owe them.

**Bills**
- Anyone can add a bill: what it was for, the amount, who paid and who it is split between.
- **Four ways to split:** equally, by shares (− and + buttons, so someone with 2 pays twice someone with 1), by percentage (must add to 100), or by exact amounts. Rounding never loses a paisa.
- Bills are grouped by month with a monthly total and the date on each row.
- **Only the person who added a bill can edit or delete it**; the database enforces this. Everyone else can only settle it.
- Shares and percentages are saved as exact amounts, so editing such a bill later shows it under Exact.

**Group screens:** *Bills*, *Balances* (everyone side by side) and *Totals* (what the group spent, your share, what you paid, and a breakdown by category).

**Settle up**
- Person to person: you pay each person who paid for you. If Punya paid ₹167 for three people and Vedant paid ₹90 for himself and Vishal, Vishal owes Punya ₹55.67 and Vedant ₹45, and Vedant owes Punya ₹55.67.
- Debts between two people net against each other, and a payment reduces only that pair's balance. You can pay any amount, or mark a payment as made another way (cash).
- UPI apps often refuse a payment to a person's UPI ID when another app starts it with a link. GoPo therefore copies the UPI ID, opens your UPI app and you pay there. GoPo settles the group when it sees the matching debit, using the same payee-aware matching as scan and pay, or asks you.
- Split loads its five tables in parallel, so the wait is the slowest request, not all of them added up.

---

## Accounts and online features

All of this is optional and needs an email account.

- **Sign in** with email and password.
- **Forgot password.** The Account screen sends a reset link whose redirect is `gopo://reset`. Opening it on the phone launches GoPo's new-password screen. **This needs your own email sender** (custom SMTP) before it works for the public; see [Backend setup](#backend-setup-supabase).
- **Delete account.** Account → Delete account removes the sign-in and your online data. Groups you created pass to a remaining member rather than disappearing for everyone; empty groups are deleted. Money records on the phone are not touched.
- **Live status.** Share one line of text ("on track this week") with a parent or friend through a code. No amounts, no transactions.
- **Companion ("Ask GoPo").** Ask plain questions about your own spending. The app sends only totals it calculated itself, never transactions or names, and the server limits each person to 20 questions a day.

---

## The home-screen widget

A Glance widget shows today's number (or the runway date in runway mode) and the days to go. Under it: three chips for ₹100, ₹500 and ₹1000 marked ✓ or ✕ for whether that amount fits today's limit, a **Can I afford?** link (each chip opens the screen with its amount), and **+ Add spend**.

---

## Design and motion

Flat, grouped surfaces rather than boxes inside boxes; Phosphor icons; light and dark themes you can switch in the app; rupee-first formatting. The tab bar has Home, Activity, People, Goals and a raised scanner button in the middle.

Motion follows one rule: **animation runs once, is read only while drawing, and then stops.** The ring on Home, the week line, the category ring, the coins and the bars are drawn straight to the canvas, so nothing recomposes per frame, and nothing keeps running afterwards except a short scanner sweep every few seconds. Screen changes use one set of timings (`Motion`). The system "remove animations" setting is respected.

The app was renamed from Tuckday (and Runway before it) to GoPo. The package id `com.runway.app` is unchanged so existing installs update in place.

---

## Privacy

- **Money records are local.** Spending, balances, goals and the lending ledger are in a Room database on the phone. Android backups are switched off.
- **Notification reading is narrow.** Only payment, banking and SMS apps are read. Everything else is dropped untouched, and messages that mention an OTP, PIN or password are never kept.
- **Camera pictures are never saved.** QR codes are read in memory.
- **The internet is used only after sign-in**, for split groups, live status, the companion and account actions.
- **The companion sees totals only,** computed on the phone.
- **Access rules live on the server.** Every table uses row-level security; writes go through security-definer functions in [`backend/`](backend).
- The Supabase key in the app is the **publishable** key, which is meant to be public. Never commit a service key, a management token or an OpenRouter key.

---

## Architecture

```
 UI (Compose) ──► Repository ──► Room (SQLite, version 7)
      │               │
      │               └──► core (pure Kotlin: Ledger, Split, Forecast, Capture, ...)
      │
      ├──► Online / Splits ──► Supabase (auth, REST, RPC, edge function)
      ├──► Notification listener ──► CaptureProcessor ──► Repository
      └──► WorkManager (hourly) ──► reminders, widget refresh
```

- **`core`** holds every rule that touches money and is covered by unit tests. The app module stays thin.
- **`Repository`** turns Room data into an immutable `AppState` (snapshot, runway, forecast, bills, last noticed payment, review list). Screens read `AppState`; they do not calculate money.
- **`Online`** is a small HTTP client for Supabase. `Splits` keeps the latest copy of your groups and reloads them in parallel.
- **Navigation** is a single `NavHost` in `AppRoot` with five tabs. The `gopo://reset` deep link is routed by `MainActivity`.
- **Database migrations** are explicit (`MIGRATION_1_2` … `MIGRATION_6_7`); the app never wipes data on upgrade. Version 7 added `Txn.scanPaid`.

---

## Project layout

```
.
├── app/                     Android app
│   └── src/main/java/com/runway/app/
│       ├── ui/              Screens and components
│       │   ├── HomeScreen.kt, HomeBlocks.kt   Home: hero, week line, category ring, jar
│       │   ├── AffordScreen.kt                Can I afford this?
│       │   ├── EntryScreen.kt, ActivityScreen.kt, ScanScreens.kt, TrackingScreen.kt
│       │   ├── SplitScreens.kt, SplitExtras.kt Split: groups, friends, bills, settle up
│       │   ├── OnlineScreens.kt               Account, reset, live status, companion
│       │   └── Design.kt, Components.kt, Motion.kt, Theme.kt, Icons.kt
│       ├── data/            Room database and repository
│       ├── capture/         Notification listener and payment processing
│       ├── online/          Supabase client and split groups client
│       ├── pay/             A payment waiting for the user to confirm
│       ├── notify/          Notifications, reminders, background work
│       ├── share/           Payment reminder links and QR codes
│       └── widget/          Home-screen widget
├── core/                    Pure Kotlin logic with unit tests
│   └── src/main/kotlin/com/runway/core/
│       ├── Ledger.kt        Daily number, cycles, essentials, funds, payday detection
│       ├── Foresight.kt     Forecast, bill due dates, afford check, payee matching
│       ├── Capture.kt       Notification parsing, de-duplication, name matching
│       ├── QuickEntry.kt    Phrase parsing
│       ├── Split.kt         Equal and weighted splits, balances, person-to-person settle-up
│       ├── Statement.kt     Bank statement rows
│       ├── Upi.kt           UPI QR parsing and payment links
│       ├── Insights.kt      Lending history and spending insights
│       └── Money.kt         Paise formatting and parsing
├── backend/
│   ├── schema.sql           Tables, security rules and functions
│   ├── migrations/          Incremental SQL, run in order (002 to 005)
│   └── functions/companion/ Supabase edge function for the companion
└── UI.md                    Design notes (written for an earlier version)
```

---

## Build and run

**Requirements:** JDK 17, Android SDK (compile and target 36), Android Studio or the command line.

Create `local.properties` if Android Studio hasn't:

```properties
sdk.dir=/path/to/Android/Sdk
```

```bash
./gradlew :app:installDebug        # debug build on a connected phone
./gradlew :app:assembleRelease     # release APK (app/build/outputs/apk/release/)
./gradlew :core:test :app:assembleRelease
```

The release and manual builds are currently signed with the **debug key** so they can be installed for testing. Replace this before publishing; users on a debug-signed build cannot update to a properly signed one without uninstalling.

### Two build variants

| Variant | Command | Notification access |
|---|---|---|
| `release` | `./gradlew :app:assembleRelease` | Yes: automatic tracking works |
| `manual` | `./gradlew :app:assembleManual` | No. For phones where Play Protect blocks an app that can read notifications. Entries are added by hand, by quick entry or by statement import. |

After installing the normal build, open Settings → Tracking and turn on notification access.

### Keeping your data when updating
Install a newer APK **over** the old one, signed with the same key and with a higher version code. Uninstalling first erases every record, and there is no backup yet.

---

## Backend setup (Supabase)

Personal tracking works fully offline. Split groups, live status, the companion and account actions need a Supabase project.

1. **Create a project.** Put its URL and publishable key in `app/src/main/java/com/runway/app/online/Online.kt` (`BASE` and `KEY`).
2. **Run the SQL.** In the SQL editor run [`backend/schema.sql`](backend/schema.sql), then each file in [`backend/migrations`](backend/migrations) in numeric order. They are written to be safe to run twice.
   - `004_bill_owner_only.sql`: the database itself refuses edits and deletes of a bill by anyone but its author.
   - `005_delete_account.sql`: the `delete_my_account` function used by in-app account deletion.
3. **Auth settings.**
   - The app signs in with email and password and does not handle an email-confirmation step, so turn email confirmation off.
   - Add `gopo://reset` to **Redirect URLs** so password-reset links open the app.
   - **Custom SMTP.** Supabase's built-in sender only emails project team members and is limited to a couple of emails an hour. Set up your own SMTP provider before expecting forgot-password to work for anyone else.
4. **Companion (optional).** Deploy [`backend/functions/companion`](backend/functions/companion) as an edge function and set the secret `OPENROUTER_API_KEY` (optionally `OPENROUTER_MODEL`). The key lives only on the server, never in the app. The function limits each person to 20 questions a day.

---

## Tests

```bash
./gradlew :core:test
```

Tests live in [`core/src/test`](core/src/test/kotlin/com/runway/core) and cover the daily number, cycles, notification parsing and de-duplication, UPI parsing, split maths (including weighted splits), the forecast, bill due dates, the afford check and payee matching. Anything that changes how a balance, the daily number or a settle-up is worked out should come with a test.

The Android UI has no automated tests; screens are checked by hand on a phone.

---

## Known limits

- **No backup or restore.** Uninstalling, clearing data or losing the phone loses everything stored locally.
- **Automatic tracking depends on the phone.** Notification access needs a manual switch, and some phones stop background apps to save battery. GoPo warns when tracking goes quiet but cannot fix it.
- **UPI apps may refuse payment links to people.** GoPo can't confirm a payment itself; it relies on the debit notification or on you.
- **Scanning needs Google Play services,** which keeps the app small.
- **Password reset email** needs custom SMTP (see above).
- **Split data loads from the server each time you open it.** There is no offline copy yet.
- **Split bills saved by shares or percent** are stored as exact amounts.
- **Android only.** Not a bank or payment app: GoPo never holds or moves money.

---

## Before a public release

Not done yet, in rough order:

1. Backup and restore of the local records.
2. A real release signing key (needs backup first, see above) and crash reporting.
3. A privacy policy that covers notification access, the camera and the optional account.
4. Custom SMTP for password reset.
5. Rotate the Supabase management token and the OpenRouter key, and redeploy the companion function so it no longer calls itself Tuckday.
6. A closed test with real users for a few weeks. The questions that matter: do they still open it in week three, and did the daily number match reality?

---

## Contributing

1. Fork the repo and create a branch from `main`.
2. Keep money logic in `core`, with a test, and keep Android code thin.
3. For database changes, add a new numbered file in `backend/migrations` and mirror it in `backend/schema.sql`.
4. Keep animation to what is needed: finite, and read only while drawing.
5. Open a pull request describing what changed and how you checked it.

There is no licence file yet. Until one is added, all rights are reserved by the authors.

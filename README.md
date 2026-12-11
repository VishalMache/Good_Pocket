# GoPo

**A calm money app for Android that tells you one number: what you can still spend today.**

GoPo is built for people in India who live on a monthly allowance, a salary or irregular income and want to know "am I okay?" without keeping a spreadsheet. It tracks spending automatically from UPI and bank notifications, keeps rent and bills aside, lets you scan and pay, and splits costs with friends in shared groups.

Your money records stay on your phone. The internet is used only for features that need other people (split groups, live status, the companion), and only after you sign in.

> Package: `com.runway.app` · Version: 0.19.0 · Android 8.0+ (API 26) · Kotlin, Jetpack Compose, Room, Supabase

---

## Contents

- [What it does](#what-it-does)
- [How the daily number works](#how-the-daily-number-works)
- [Split groups](#split-groups)
- [Privacy](#privacy)
- [Project layout](#project-layout)
- [Build and run](#build-and-run)
- [Backend setup (Supabase)](#backend-setup-supabase)
- [Tests](#tests)
- [Known limits](#known-limits)
- [Contributing](#contributing)

---

## What it does

### Know where you stand
- **Daily number.** Money you can spend today after essentials, savings and reserves are set aside. Shown on the home screen as a fuel-style gauge with a marker for how far through the day you are ("On pace" or "Spending fast"), and in a home-screen widget.
- **Home at a glance.** A one-line balance (tap to hide amounts), a 7-day spending chart against your daily limit, this month's spending by category, and money between friends.
- **Leftover jar.** Unspent daily money can be collected in a jar instead of raising later days, with progress towards a goal. You can put it back into spending at any time.
- **Two modes.** A *fixed payday* mode (a cycle that ends when your money arrives) and a *runway* mode for people with no fixed payday, which shows how many days your money will last at your recent pace.
- **Essentials.** Rent, subscriptions and bills are reserved up front, so the daily number is honest. Repeating payments are spotted and offered as essentials.
- **Goals and savings.** A saving goal that grows when you spend under the daily limit, plus sinking funds (money set aside gradually towards a date).
- **Wishlist.** Add something you want and GoPo reminds you after a waiting period, with the price shown as days of spending.
- **Weekly review and check-in.** A 60-second look at where the money went, and a two-number weekly check to keep the limit accurate.
- **Payday detection.** Money that looks like the start of a new cycle is flagged for you to confirm. GoPo never starts a cycle on its own.

### Track without typing
- **Automatic capture.** Reads payment and bank notifications from UPI and banking apps on the phone, ignores everything else, and de-duplicates the same payment reported by several apps. New payments land in a short "to confirm" list, one tap each.
- **One Add screen.** One field takes an amount, or words typed or spoken: `40 chai cash`, `lent 500 to Rahul`. It fills in the type, category, wallet, person and note as you go, and several entries (`40 chai, 60 auto`) are checked and saved together.
- **Activity calendar.** Switch the activity list to a month calendar showing each day's spending and days money came in.
- **Bank statement import.** Bring in rows from a statement file.
- **Lending ledger.** Track money you lent, repayments, and how quickly each friend usually pays back.

### Pay
- **Scan and pay.** A scan button sits in the middle of the tab bar. The scanner (Google ML Kit, from Play services) zooms in on small codes by itself, focuses on tap, has a torch, and can read a QR from a photo. GoPo shows what the payment costs you in days of spending and when your money would run out, then opens the UPI app you used last, straight to the payment. When you come back it asks whether the payment went through and records it.
- **Payment reminders.** Send a friend a UPI payment link or QR to collect what they owe you.

### Split with friends
Shared groups with invite codes, bills split equally or by exact amounts, and settle-up through your UPI app. See [Split groups](#split-groups).

### Stay connected (optional, needs an account)
- **Live status.** Share one line of text ("on track this week") with a parent or friend through a code. No amounts, no transactions.
- **Companion.** Ask plain questions about your own spending. The app sends only totals it calculated itself, never transactions or names, and the server limits questions per day.

### Look and feel
Material 3, light and dark themes you can switch in the app, rupee-first formatting, and a home-screen widget. The app was renamed from Tuckday to GoPo; the package id `com.runway.app` is unchanged so existing installs update in place.

---

## How the daily number works

All money rules live in the plain Kotlin module [`core`](core), which has no Android code and is covered by unit tests.

1. Start from the money you have in bank and cash.
2. Set aside essentials still to be paid this cycle, an emergency reserve, saved money, debts and goal funds.
3. Divide what is left by the days remaining in the cycle. That is today's number.
4. Spend less and the extra either spreads over later days or is saved, depending on your choice. Spend more and tomorrow's number shrinks.

In runway mode, step 3 becomes "how many days will this last at my recent daily average".

---

## Split groups

Split groups are shared through Supabase, so every friend sees the same bills on their own phone.

**Create and join**
- Create a group, share its invite code (for example by WhatsApp), and friends join with it.
- People who haven't joined yet can still be added by name and phone number, with a UPI ID filled in for them.

**Bills**
- Anyone can add a bill: what it was for, the amount, who paid, and who it is split between, equally or by exact amounts.
- **Only the person who added a bill can edit or delete it.** Everyone else sees it read-only and can only settle it.

**Settle up**
- Settle-up works person to person: you pay each person who paid for you. If Punya paid ₹167 for three people and Vedant paid ₹90 for himself and Vishal, then Vishal owes Punya ₹55.67 and Vedant ₹45, and Vedant owes Punya ₹55.67.
- Debts between two people net out against each other, and payments already made reduce only that pair's balance.
- You can pay any amount, for example part of what you owe.
- Payments can be marked "paid another way" for cash.

**Paying with UPI**
UPI apps often refuse a payment to a person's UPI ID when another app starts it with a payment link ("declined for security reasons"). Payments to shops through QR codes are not affected. For group settle-up, GoPo therefore copies the person's UPI ID, opens the UPI app you choose, and you pay there as normal. GoPo then settles the group when it sees the matching debit notification, or asks you when you come back.

---

## Privacy

- **Money records are local.** Spending, balances, goals and the lending ledger are stored in a Room database on the phone. Backups are switched off.
- **Notification reading is narrow.** Only payment, banking and SMS apps are read. Everything else is dropped untouched, and unrecognised messages that mention an OTP, PIN or password are never kept.
- **Camera pictures are never saved.** QR codes are read in memory.
- **The internet is used only after sign-in**, for split groups, live status and the companion.
- **The companion sees totals only.** The summary is computed on the phone; transactions and names are never sent.
- **Access rules live on the server.** Every table uses row-level security, so people reach data only through the rules and functions in [`backend/schema.sql`](backend/schema.sql).
- The Supabase key in the app is the **publishable** key, which is meant to be public.

---

## Project layout

```
.
├── app/                     Android app (Jetpack Compose, Room, WorkManager, Glance widget)
│   └── src/main/java/com/runway/app/
│       ├── ui/              Screens: home, activity, people, goals, split, scan and pay, settings
│       ├── data/            Room database and repository
│       ├── capture/         Notification listener and payment processing
│       ├── online/          Supabase client, split groups client
│       ├── pay/             Payment waiting for the user to confirm
│       ├── notify/          Daily notification, reminders, background work
│       ├── share/           Payment reminder links and QR codes
│       └── widget/          Home-screen widget
├── core/                    Pure Kotlin logic with unit tests
│   └── src/main/kotlin/com/runway/core/
│       ├── Ledger.kt        Daily number, cycles, essentials, funds, payday detection
│       ├── Capture.kt       Notification parsing, de-duplication, name matching
│       ├── QuickEntry.kt    Phrase parsing
│       ├── Statement.kt     Bank statement rows
│       ├── Upi.kt           UPI QR parsing and payment links
│       ├── Split.kt         Equal splits, balances, person-to-person settle-up
│       └── Insights.kt      Lending history and spending insights
├── backend/
│   ├── schema.sql           Tables, security rules and functions
│   ├── migrations/          Incremental SQL, run in order
│   └── functions/companion/ Supabase edge function for the companion
└── UI.md                    Design notes (written for an earlier version)
```

---

## Build and run

**Requirements:** JDK 17, Android SDK (compile and target 36), Android Studio or the command line.

Create `local.properties` with your SDK path if Android Studio hasn't:

```properties
sdk.dir=/path/to/Android/Sdk
```

Build and install a debug build on a connected phone:

```bash
./gradlew :app:installDebug
```

Build a release APK:

```bash
./gradlew :app:assembleRelease
```

The release and manual builds are currently signed with the **debug key** so they can be installed for testing. Replace this before publishing.

### Two build variants

| Variant | Command | Notification access |
|---|---|---|
| `release` | `./gradlew :app:assembleRelease` | Yes, automatic tracking works |
| `manual` | `./gradlew :app:assembleManual` | No. For phones where Play Protect blocks installing an app that can read notifications. Entries are added by hand, by quick entry or by statement import. |

After installing the normal build, open the Tracking screen from Settings and turn on notification access so GoPo can read payment notifications.

---

## Backend setup (Supabase)

The app works fully offline for personal tracking. Split groups, live status and the companion need a Supabase project.

1. **Create a Supabase project.** Put its URL and publishable key in `Online.kt` (`BASE` and `KEY` in `app/src/main/java/com/runway/app/online/Online.kt`).
2. **Run the SQL.** In the SQL editor, run [`backend/schema.sql`](backend/schema.sql), then any files in [`backend/migrations`](backend/migrations) you haven't applied, in numeric order. Every file is written to be safe to run twice.
3. **Sign-in.** The app signs in with email and password. Turn off email confirmation in Supabase Auth settings, because the app does not handle the confirmation step.
4. **Run migrations in order**, including `004_bill_owner_only.sql`, which makes the database (not just the app) refuse edits and deletes of a bill by anyone but its author.
5. **Companion (optional).** Deploy [`backend/functions/companion`](backend/functions/companion) as an edge function and set the secret `OPENROUTER_API_KEY` (and optionally `OPENROUTER_MODEL`). The function limits each person to 20 questions a day.

---

## Tests

The money rules, notification parser, UPI parsing and split maths are unit tested:

```bash
./gradlew :core:test
```

Tests live in [`core/src/test`](core/src/test/kotlin/com/runway/core). Anything that changes how a balance, the daily number or a settle-up is worked out should come with a test.

---

## Known limits

- **UPI apps may refuse payment links to people.** See [Paying with UPI](#split-groups). GoPo can't confirm a payment itself. It relies on the debit notification or on you.
- **Automatic settle-up matches on amount and time.** Two identical debits within an hour could settle the wrong one.
- **Notification access** needs a manual switch in Android settings, and some phones stop background apps to save battery.
- **GoPo can't pay for you.** Only NPCI-approved UPI apps can take your UPI PIN, so a payment always finishes in your UPI app. GoPo gets you there in one tap.
- **Scanning needs Google Play services.** The QR model comes from Play services, which keeps the app small.
- **Android only.** There is no iOS app.
- **Not a bank or a payment app.** GoPo never holds or moves money. Payments go through your own UPI app.

---

## Contributing

1. Fork the repo and create a branch from `main`.
2. Keep money logic in `core`, with a test, and keep Android code thin.
3. For database changes, add a new numbered file in `backend/migrations` and mirror it in `backend/schema.sql`.
4. Open a pull request describing what changed and how you checked it.

There is no licence file yet. Until one is added, all rights are reserved by the authors.

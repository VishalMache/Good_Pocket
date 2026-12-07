# Tuckday UI reference (version 0.5.0)

Everything the user can see in the app today, for planning the redesign. Taken from the code; not every screen has been checked on a phone in this version.

---

## 1. Design foundations

Source: `ui/Theme.kt`. Built with Jetpack Compose and Material 3. Light or dark follows the phone; there is no in-app switch.

### Colours

| Role | Light | Dark | Used for |
|---|---|---|---|
| Primary | `#0F6B5C` | `#6FD3BB` | Main buttons, links, positive amounts, progress |
| Primary container | `#D5EFE7` | `#124A40` | Icon circles, selected category, avatars |
| Secondary container | `#DCEEE8` | `#1F3A34` | Selected chips, tonal buttons, tab highlight |
| Tertiary container | `#FFEBC2` | `#3B2F10` | Amber prompt cards, "to confirm" icons |
| Background | `#F4F7F6` | `#0B0F0E` | Screen |
| Card | `#FFFFFF` | `#151B19` | Cards, bottom bar |
| Text | `#131C1A` | `#E6ECEA` | Main text |
| Muted text | `#586662` | `#9DAAA6` | Secondary text |
| Outline (soft) | `#DDE5E2` | `#29322F` | Dividers |
| Error | `#B3401F` | `#FF9E80` | Overdue, over limit, delete |

**Home hero gradient** (diagonal): green `#148069 → #0A4A3F` (dark: `#14614F → #0A2E27`). When over the limit, or under 14 days of runway: orange `#B24A27 → #7C2C12` (dark: `#7A3018 → #3F170A`). Text on it is white.

### Type
System font (Roboto or the phone's font). No custom typeface.

| Style | Look | Used for |
|---|---|---|
| displayLarge | 52sp bold, tight | Daily number, amount entry |
| displaySmall / Medium | bold | Section totals |
| headlineSmall / Medium | semibold / bold | Question headings |
| titleLarge / Medium / Small | semibold | Screen titles, card titles |
| body / label | Material default | Text, chips |

### Shape and spacing
- Corner radius: 10, 12, 16, 20, 28dp. Cards use 20; buttons and fields 16; the hero 28.
- Screen padding 16dp. Gap between cards 8–12dp.
- Primary button: full width, 54dp tall.

### Icons and brand
- Material "Rounded" icons.
- App icon: white hand-drawn rupee sign. Brand colour `#0F6B5C`.
- Name shown: **Tuckday**.

---

## 2. Reusable components
Source: `ui/Components.kt`.

| Component | What it is |
|---|---|
| Panel | Rounded card; optionally tappable |
| Nudge | Amber card with title, text, an action and an optional dismiss |
| SectionTitle | Small muted heading |
| Muted | Small grey text |
| Line | Label on the left, value on the right |
| IconBadge | Icon in a circle |
| MenuRow | Icon, title, subtitle, arrow |
| Chip | Selectable pill |
| AmountField | Outlined number field with "₹" |
| NameField | Outlined text field |
| PrimaryButton | Large filled button |
| SubScreen | Top bar with back arrow, plus content |
| TxnRow | Icon, title, detail line ("Food · Bank · Today"), signed amount |
| EmptyState | Large icon, title, one line |
| CategoryGrid | 2 × 4 tiles: Food, Travel, Shopping, Bills, Study, Health, Fun, Other |
| Bar | Thin animated progress bar |

---

## 3. Navigation

```
First launch → Setup → Tracking checklist → Home

Bottom bar:  Home | Activity | Friends | Goals        (top right: Settings gear)

Home ─┬─ Add (Spent / Received / Lent / Got back)
      ├─ Scan & pay → Before you pay → UPI app → "Did it go through?"
      ├─ Review · Your week · Money check · Tracking
      └─ Setup (new cycle / edit plan)
Activity → Edit entry
Friends  → Person → Add · Reminder sheet
Goals    → fund and wish dialogs
Settings → Tracking, Apps read, Payees, Not understood, Your week, Plan, New cycle
```

- The bottom bar shows only on the four tabs.
- Back on any other tab returns to Home.
- Floating button: "Add" on Activity, "Lend money" on Friends, none on Home or Goals.

---

## 4. Screens

### 4.1 Home (`HomeScreen.kt`)
Top to bottom. Items marked * appear only when relevant.

1. **Hero card**
   - "You can spend today" (or "Over today's limit by")
   - Large animated amount
   - Bar and "Spent ₹X of ₹Y"
   - Pills: "N days to go", "Tomorrow ₹X"; *"Kept 20% lower for your first 5 days"
   - Single-pill alternatives: short of essentials, spreading over 7 days, last day
2. **Runway hero** (replaces 1 when there is no fixed payday): "Your money lasts until", date, days, daily pace and free money
3. **Quick actions:** Spent, Received, Lent, Got back
4. **Scan & pay** row
5. **Prompts*** (amber, can stack): money arrived / payday passed, payments to confirm, your week, repeating payment, weekly money check, turn on tracking
6. **Saving for*** goal card with progress
7. **Your money:** bank, cash, "Safe to spend" (expands to the amounts set aside), buttons "Money arrived" and "Check balances"
8. **Essentials this cycle***: name, paid of total, bar
9. **Recent:** last 4 entries, "See all"

### 4.2 Add / Edit (`EntryScreen.kt`)
- Title: "Add", "Edit" or "What was this?"; delete icon when editing.
- Type chips (scroll sideways): Spent, Received, Lent, Got back, Borrowed, Paid back, Moved.
- Large amount, tap to show or hide the in-app number pad.
- Bank / Cash chips.
- Per type:
  - **Spent:** category grid, "Paid from an essential?" chips
  - **Lent:** effect on daily limit and the person's repayment history, person chips, new name, expected-back chips
  - **Borrowed:** explanation card, person, "Pay back by"
  - **Got back / Paid back:** person chips with amounts
  - **Moved:** one line of explanation
- Optional note; "Save" or "Confirm" at the bottom.

### 4.3 Review (`ReviewScreen.kt`)
One captured payment at a time, with "N left".
- Big card: paid or received, amount, payee, time
- Spend: essential chips, category grid (one tap saves), "It was lending, or something else"
- Income: "(Name) paid me back", "It's my monthly money", "It's new money", "Something else"
- "Not a real payment" (confirms) and "Skip for now"
- End state: "All caught up"

### 4.4 Activity (`ActivityScreen.kt`)
Filter chips (All, To confirm, Spent, Received, Friends), entries grouped by day with the day's spending, empty state.

### 4.5 Friends and person (`FriendsScreens.kt`)
- Summary card: "Friends owe you", plus "You owe" when relevant
- "I borrowed money" button
- Lists: Waiting for, You owe, Settled (initial, name, due text, amount)
- **Person page:** rename icon, balance card(s) with due date and "Change date", actions (Got money back, Send reminder, Lend more, I paid back, Borrow more), history
- **Reminder sheet:** QR card preview, "Send on WhatsApp", "Share another way", "Change my UPI ID"
- **Payment details dialog:** name and UPI ID

### 4.6 Goals (`GoalsScreen.kt`)
- **Sinking funds:** name, amount set aside, bar, target and date, daily amount; Spend from it, Edit, Close
- **Wishlist:** name, price, days of spending, countdown and skip plan; after 48 hours "I bought it" / "Not now"
- Dialogs: new or edit fund (name, amount, 1/3/6/12 months or date picker), add wish
- Empty cards explain each feature

### 4.7 Scan & pay (`ScanScreens.kt`)
- Camera permission page
- Full-screen camera, white square, hint card at the bottom
- **Before you pay:** payee, amount, cost in days, what's left, category grid, "Payment refused? Copy the UPI ID", "Pay with UPI app"
- On return: "Did the payment go through?" dialog

### 4.8 Your week (`WeekScreen.kt`)
Three swipe-style steps with dots and "Next": Where it went (total, top 5 categories), Small spends, One thing to try.

### 4.9 Setup / New cycle / Plan (`SetupScreen.kt`)
Same questions in three modes.

| Mode | Title | Steps |
|---|---|---|
| First run | Set up Tuckday | Welcome, Money, Date, Essentials, Safety |
| Payday | New money cycle | Money, Date, Essentials, Safety |
| Edit | Your plan | One scrolling page |

- Progress bar, step animation, fixed bottom button
- Date: date picker or "No fixed payday" switch
- Essentials: cards, "+ Food/Travel/Rent/Recharge/Laundry/Other" chips, dialog (name, amount, day/week/month)
- Safety: emergency reserve, spread or save, goal fields, "Go gently at first" switch, live preview of the daily number

### 4.10 Settings and sub-pages (`SettingsScreens.kt`, `TrackingScreen.kt`)
- **Settings:** Tracking group; Your money group (week, plan, new cycle, release savings, UPI ID); pinned-notification switch; version note
- **Automatic tracking:** checklist of four steps (read messages, notifications, battery, widget), each with "Done" or a button
- **Apps Tuckday reads:** search and switches
- **Remembered payees:** list with "Forget"
- **Not understood:** raw messages, "Clear"
- **Money check:** two amount fields, difference preview, "Confirm"

---

## 5. Outside the app

| Surface | Content |
|---|---|
| Widget 2×2 (`DailyWidget.kt`) | "Left today", amount, days left, "+ Add spend". Runway: date and days |
| Pinned notification | Amount left (or runway date), daily limit, "Add spend" |
| Payment notification | Amount and payee, what's left, buttons (Food, Travel, Other… or repayment / new cycle) |
| Reminders | New cycle, money check, friend due, you owe, wish ready |
| QR reminder image 720×960 (`Reminder.kt`) | White card: "Pay (name)", amount, QR, UPI ID, "Sent from Tuckday" |

---

## 6. Motion (`Motion.kt`)

| Moment | Animation |
|---|---|
| Open a screen | Slide from right + fade, 320ms in / 200ms out |
| Back | Reverse |
| Add screen | Rises from the bottom |
| Switch tab | Fade with slight scale, 210ms |
| Setup, review, week steps | Horizontal slide |
| Amounts | Count to the new value, 500ms |
| Bars | 500–600ms fill |
| Number pad | Expand and fade |
| Keys | Light vibration |

---

## 7. Writing style
Short, plain sentences, "you", no blame ("Any difference is recorded, with no judgement"). Amounts use Indian grouping (₹1,00,000), with paise only when present.

---

## 8. Weak spots worth redesigning
These are my assessment, not user testing.

1. **Home is long and busy.** Several amber prompts can stack and push balances off screen. One prompt area with a priority order would help.
2. **Too many equal-looking cards**, so there is little hierarchy below the hero.
3. **Add screen hides types.** Borrowed, Paid back and Moved sit off screen.
4. **Number pad crowds the form** and can hide the due-date chips.
5. **"Friends" now also means borrowing**; "People" may fit better. It shows a large ₹0 when only you owe.
6. **Your week is buried** in Settings when the Home prompt isn't showing.
7. **Runway mode still says "cycle" and "daily limit"** in places (essentials heading, Settings, money check).
8. **No identity of its own:** default font, stock icons, standard Material components.
9. **Amber is used for every prompt**, urgent or not.
10. **Widget** has spare space and one size of layout.
11. **No theme choice**, and accessibility (large text, screen reader, contrast) hasn't been checked.

---

## 9. Your decisions (fill in)

- Apps whose look you like:
- Style (calm / bold / playful / minimal):
- Colours to keep or change:
- Dark, light or both first:
- Screens that bother you most:
- Anything to remove:
- Anything missing:

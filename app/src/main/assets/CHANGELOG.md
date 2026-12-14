# Arth release notes

## 0.9.0 · 14 Dec 2026
### New
- Quarterly and yearly budgets: switch the Budget tab between Month, Quarter and Year. Monthly budgets add up (₹8,500 a month is ₹25,500 a quarter) and you see what's been spent, what's left and how far through the period you are.
- Any budget can reset every month, quarter or year. Use a quarter or a year for lumpy costs like insurance, school fees, festivals or holidays. In the month view these show apart, each over its own quarter or year.
- The year follows the financial year (April to March) by default. You can switch it to January to December.
- Tap a budget line ("₹4,500 of ₹8,500") to see its payments for that month, quarter or year. Edit is a separate button on the line.
- Investments, redesigned:
  - Tiles for stocks, ETFs, mutual funds and bonds show how many you hold and their value. Tap a tile to filter.
  - "Where it's held" lists each broker (Zerodha, Groww…) and each fund house, with value and share. Tap one to filter.
  - Readable company and fund names ("Infosys", "Parag Parikh Flexi Cap Fund"), each with its own badge.
  - Tap a holding for its details: units, price, cost, gain, broker or folio, ISIN, and the SIP payments that went into it.
  - New drawn icons for each investment type.
- SIP tracking: Arth matches each SIP payment from your bank to the mutual fund it bought, using the purchases listed in your statement (same amount, a few days apart). Later payments of the same SIP follow automatically. The Investments screen lists your SIPs with fund, amount, day and account, and the payment's details show "Invested in …".

### Improved
- Review: the payment being reviewed is outlined with a "Now reviewing" label, a large amount, the account and the original message. Others are listed under "Up next".
- When you change a category, the payment is shown at the top of the list of categories, and its card is marked "Changing this one".
- Budget dialogs scroll on small screens.

## 0.8.0 · 13 Dec 2026
### New
- Sub-categories: every category can have types, e.g. Bills and recharges → Electricity, Mobile recharge, Broadband and Wi-Fi, Cooking gas, Water, DTH. About 50 types are built in across bills, food, groceries, transport, shopping, health, travel, subscriptions and more, and you can add your own.
- Arth fills in the type from the payee where it can (BESCOM → Electricity, Swiggy → Food delivery). Change it on any payment and choose "Always" to remember it for that payee.
- Payments tab: pick one category to see its types with their totals, and filter by type.
- Menu (☰ at the top right of Home): your profile, then Bank accounts, Cards, Meal cards and wallets, Investments, Categories and types, Scam alerts, SMS and notifications, Gmail, Daily summary, Privacy, and What's new, each in its own section.
- Accounts and cards: rename, give your own nickname (e.g. "Salary account"), change the type, add or remove, and see each one's payments this month.
- Notifications bell (🔔 at the top of Home) with a count: scam warnings, payments to check, Gmail that needs reconnecting, a new investment statement and app updates. A high-risk scam warning also stays on Home.
- The Arth logo and a greeting on Home. Add your name in the menu to see it there.
- Themed app icon on Android 13 and later.

### Fixed
- "Paid from" list now scrolls, is grouped into bank accounts, cards, and meal cards and wallets, and always shows the meal card option.
- A meal card can be added without a card number, since Pluxee messages often have none. Debit cards are now a separate type.

## 0.7.0 · 13 Dec 2026
### New
- Investments: Arth now reads your monthly Consolidated Account Statement (CAS) from CDSL, NSDL, CAMS or KFintech. One screen shows your stocks, ETFs, bonds and mutual funds across every broker (Zerodha, Groww and others) and fund house, with value, gain on funds, split by type and value by statement.
- The CAS is found in your Gmail automatically, or you can open the PDF from your phone. The PDF is locked with your PAN: you enter it once and it is kept encrypted on this phone only.
- The daily scan picks up each new statement and mentions it in the evening summary.
- Category icons: every category now has an icon (🛒 groceries, 🍽️ dining, ⛽ fuel …) in lists, filters and charts. You can pick an icon for your own categories.
- Release notes: this "What's new" page, shown once after each update and kept under Privacy and settings.

### Improved
- Salary SMS now shows your employer's name instead of the bank's wording, for any bank.
- Autopay and NACH payments show the fund or company they go to.
- Goals have a purpose (retirement, house, car, children, education, emergency, travel, wedding) and can be funded by more than one payment.

## 0.6.0 · 13 Dec 2026
### New
- Salary counts for the month it pays for. A salary that lands in the last week of the month, or a day or two early or late for a holiday, is counted for the next month. You can change this under Budget → Salary.
- Month scans look 10 days back, so an early salary is not missed.
- Goals found in your payments: monthly SIPs, ETF autopays, deposits and transfers to your own or a joint account are suggested as goals. Payments linked to a goal count as saving, not spending.

## 0.5.1 · 13 Dec 2026
### Fixed
- Pluxee meal wallet top-ups without a card number are read, credited to your meal card and need no review.

## 0.5.0 · 13 Dec 2026
### New
- Payments tab: every payment for the month, filtered by spent, received, transfers and category, with search.
- Tap any payment for its details: when, which account, how it was paid, category and other payments to the same payee.
- Review by swiping: right to accept, left to choose another category, with undo.
- Budget planner: set your income, add or change envelopes, create your own categories with colours.
- Budget suggestions show exactly what will change before you apply them.
- Meal cards (Pluxee, Sodexo, Zeta) as their own account with a balance.
- Colour-coded categories with a colour-blind-safe palette.
- Home is tappable: totals, categories and bills open the matching payments.

## 0.4.1 · 10 Dec 2026
### Changed
- Lite build can read bank emails from Gmail too.
- Lite and Full now share one app name on the phone. Install only one of them.

## 0.4.0 · 9 Dec 2026
### New
- Gmail: connect one or more Gmail accounts and Arth reads bank alert emails (HDFC, Axis, Bank of Baroda, BOBCARD and others). Arth only talks to Gmail; nothing else leaves the phone.

## 0.3.0 · 9 Dec 2026
### New
- Monthly overview with charts.
- Daily automatic scan and an evening summary.
- Transfers between your own accounts and credit-card bill payments are detected so they are not counted twice.

## 0.2.0 · 6 Dec 2026
### New
- Monthly report: scan one month of bank SMS and see where the money went.

## 0.1.1 · 29 Nov 2026
### New
- Lite build that installs from a browser.

## 0.1.0 · 29 Nov 2026
### New
- First build: reads bank SMS and notifications on the phone, sorts spending into categories, monthly budget and tax overview. All data stays on the phone, encrypted.

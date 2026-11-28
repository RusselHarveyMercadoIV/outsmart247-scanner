# Outsmart247 Scanner — Plan

Android app for the "Convenience Store Price List" Google Sheet: barcode checkout, price check,
barcode linking, manual search, print/photocopy services and GCash logging.

## Ground rules (the sheet is shared with another app we don't control)

- Never change the sheet's structure: no new tabs/columns, no renames.
- Only **append** rows to `Sales` and `GCash`, in exactly the existing column format,
  and only **write column K (Barcode)** on category tabs.
- Rows we write use `Device = Scanner`. IDs follow the existing format:
  `S`/`G` + base36 epoch-ms (uppercase) + 3 random chars, e.g. `SMWN0C4GWRR2`.
- `Sales Calc` matches cost by `Product|Brand|Size`, so sale rows copy those values verbatim.
- Stock (`Qty`) is **not** decremented (maybe later, behind a setting).

## Sheet layout

- **Category tabs** (Beverages, Snacks, … School and Office Supplies): header on row 4, data from row 5.
  `Product | Brand | Size / Unit | Qty | Cost Price | Custom Markup % | Markup Used | Selling Price | Profit | Notes | Barcode`.
  Barcode is text, multiple barcodes comma-separated. Tabs are detected by their header row, not by name.
- **Sales**: `Date | Time | Sale ID | Product | Brand | Size | Qty | Price | Line Total | Sale Total | Cash | Change | Device`.
  One row per line item; Sale Total / Cash / Change only on the first row of a sale. Date and Time are real
  date/time values (`yyyy-mm-dd`, `h:mm:ss`).
- **GCash**: `Date | Time | Txn ID | Type | Amount | Fee | Fee Paid | Cash Drawer | GCash Wallet | Ref No. | Customer No. | Device | Notes`.
  Ref No. and Customer No. are text.

## Business rules

- **GCash fee**: ₱5 per started ₱500 → `ceil(amount / 500) * 5` (editable per transaction).
  | Type | Fee Paid | Cash Drawer | GCash Wallet |
  |---|---|---|---|
  | Cash-in | Cash, on top | +amount +fee | −amount |
  | Cash-out | Deducted | −(amount − fee) | +amount |
  | Cash-out | Via GCash, on top | −amount | +amount +fee |
- **Services** (per page, editable in Settings): Print B&W ₱5, Print Color ₱10, Photocopy B&W ₱3,
  Photocopy Color ₱5; Long bondpaper +₱2. Logged as e.g. `Print B&W | Service | Long, per page`.
- **Duplicate barcodes**: if a scan matches several rows (e.g. pack vs per-piece), ask which one.

## Architecture

- **Backend**: standalone Google Apps Script web app (`backend/`), opens the sheet by ID, protected by a
  shared API key (Script Property). Actions: `ping`, `products`, `linkBarcode`, `recordSale`, `recordGcash`.
  Writes take a script lock; `recordSale`/`recordGcash` are idempotent by ID (safe to retry).
- **Android** (`android/`): Kotlin, Jetpack Compose, Room (product cache + outbox of pending writes),
  DataStore (settings), OkHttp + kotlinx.serialization, CameraX + ML Kit barcode scanning.
- **Auto-sync** (WorkManager): every 15 min with internet, on app open if last sync > 2 min old, and an
  upload right after each sale/GCash entry (retried automatically when internet returns). "Sync now" is optional.

## Phases

1. **Foundation** — Apps Script backend; Android project; settings; product sync into Room; outbox.
2. **Scanner + price check** — CameraX/ML Kit scanner screen, lookup, duplicate-barcode picker.
3. **Search + link barcode** — normalized search (ignores spaces/dashes/case); link with conflict warning.
4. **Checkout + services** — cart, services sheet, cash/change, record sale (offline-queued).
5. **GCash** — cash-in/out form with auto fee and drawer/wallet math.
6. **Polish** — hardware (keyboard-wedge) scanner support, sounds/vibration, signed APK, setup guide.

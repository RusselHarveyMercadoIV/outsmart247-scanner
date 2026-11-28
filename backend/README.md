# Backend setup (Google Apps Script)

The app talks to your sheet through a small Apps Script web app. It is a **standalone** script, separate
from anything the other app uses, so it can't interfere with it.

1. Go to <https://script.google.com> → **New project**. Name it `Outsmart247 Scanner API`.
2. Replace the contents of `Code.gs` with [`Code.gs`](Code.gs).
3. **Project Settings** (gear) → tick **Show "appsscript.json"** → open it in the editor and replace it
   with [`appsscript.json`](appsscript.json).
4. **Project Settings → Script properties → Add script property**:
   - `SHEET_ID` = the ID in your sheet's URL: `https://docs.google.com/spreadsheets/d/<SHEET_ID>/edit`
5. In the editor, choose the `setup` function and click **Run**. Approve the permissions prompt
   (it only needs access to spreadsheets). The execution log prints your sheet name and an **API key**.
6. **Deploy → New deployment → Web app**
   - Execute as: **Me**
   - Who has access: **Anyone**
   - Click **Deploy** and copy the **Web app URL** (ends in `/exec`).
7. Put the connection into GitHub so every APK comes ready to use (one time):
   repo on github.com → **Settings → Secrets and variables → Actions → New repository secret**
   - `SHEET_WEB_APP_URL` = the Web app URL
   - `SHEET_API_KEY` = the API key

   Then re-run the latest **Build** under **Actions** (or push anything) and install the new APK.
   It connects on first launch, with no typing on the phone.

   (Alternative without secrets: paste both values in the app's **Settings** screen once; the phone
   remembers them across updates.)

Keep the API key private: anyone with the URL **and** key can add rows to your sheet. It is never in the
code, but it is inside APKs built with the secrets, so don't post the APK publicly.

## Updating the script later

Paste the new code, then **Deploy → Manage deployments → (edit) → Version: New version → Deploy**.
The URL stays the same.

## Quick test from a computer

```sh
curl -sL "<WEB_APP_URL>?action=ping&key=<API_KEY>"
```

## What it writes

| Action | Writes |
|---|---|
| `recordSale` | appends rows to **Sales** (`Device = Scanner`) |
| `recordGcash` | appends one row to **GCash** (`Device = Scanner`) |
| `linkBarcode` | updates the **Barcode** cell of one product row |

It never inserts columns, renames tabs, or edits prices or Qty.

<img src="assets/icon.svg" width="64" height="64" alt="">

# outsmart247-scanner

Android app for the store's Google Sheet: scan barcodes for checkout, price check, link barcodes to
products, search products manually, sell print/photocopy services and log GCash cash-in/out.

See [PLAN.md](PLAN.md) for the design and the rules the app follows when writing to the sheet.

| Folder | What |
|---|---|
| [`backend/`](backend/) | Google Apps Script web app that reads/writes the sheet — [setup guide](backend/README.md) |
| [`android/`](android/) | Android app (Kotlin, Jetpack Compose) |

## Getting the APK

The app is built on GitHub, so nothing Android-related needs to be installed locally.
Every push runs [`.github/workflows/build.yml`](.github/workflows/build.yml):

1. Open the repo on GitHub → **Actions** → the latest **Build** run.
2. Download **outsmart247-scanner-apk** under *Artifacts*, unzip it, and copy `app-debug.apk` to the phone.
3. Install it (allow "install unknown apps" for your file manager the first time).
   Newer builds install over the old one and keep the app's data.

## In-app updates

Every push to `main` publishes a GitHub **release** with the APK. When a phone runs an older build, the home
screen shows **Update available → Update**; one tap downloads it and Android asks to confirm the update
(the very first time it also asks to "Allow from this source"). App data and unsent sales are kept.

The repo is private, so the app needs a **read-only** token to see releases. One-time setup:

1. github.com → your avatar → **Settings → Developer settings → Personal access tokens → Fine-grained tokens →
   Generate new token**
   - Repository access: **Only select repositories** → `outsmart247-scanner`
   - Permissions → Repository → **Contents: Read-only** (nothing else)
   - Expiration: the longest allowed (you'll need to renew it when it expires)
2. Repo → **Settings → Secrets and variables → Actions → New repository secret**: `UPDATE_TOKEN` = the token.
3. Install one APK built after that (from the Actions page). From then on, updates come through the app.

The token can only read this repo (code and releases); it is inside the APK, so keep the APK private.

## Develop

```sh
# backend tests (Node 18+)
node --test backend/test/backend.test.js
```

Building the Android app locally is optional (JDK 17, Android SDK, Gradle 8.11):
`cd android && gradle testDebugUnitTest assembleDebug`.

# Personal Budget App Template

A generic, self-hosted budgeting app starter with an Android client, a Cloudflare Worker API, Cloudflare D1 storage, and Plaid account linking.

This repository contains source code and synthetic tests only. It intentionally contains no bank connections, transactions, balances, budgets, access tokens, account identifiers, production hostnames, or deployment IDs.

## Included

- Android app built with Kotlin and Jetpack Compose
- Light and dark cinematic UI
- Plaid Link account connection flow
- Incremental transaction synchronization
- Encrypted Plaid access-token storage in D1
- Monthly category budgets and editable transaction overrides
- Credit-card payments and internal transfers excluded from spending totals
- Refund-aware expense totals
- Recurring-subscription detection and renewal estimates
- Category progress, weekly summary, and subscription notifications
- Offline Android cache and periodic WorkManager refresh
- Local Flask server for sandbox development and recovery

## Understand the Review filter

**Activity > Review** shows only posted transactions that the automatic classifier could not identify confidently, such as an unknown merchant or an ambiguous payment-app description. An empty Review screen means there are no unresolved items for the selected month.

Changing a transaction currently saves an override for that transaction only. It does **not** automatically create a rule for future charges from the same merchant. Merchant-rule learning is a deliberate future feature; it should include a clear “apply to future transactions” choice rather than silently changing history.

## Configure your own copy

Every person should deploy their own backend and use their own Plaid developer account. Never share one person's API token, Plaid Item, or financial database with another installation.

1. Fork or clone this repository.
2. Choose a unique Android application ID and update `com.example.personalbudget` in the Gradle and Kotlin files.
3. Add that package name in the Plaid dashboard.
4. Copy `server/.env.example` to `server/.env` for local Plaid sandbox work.
5. Create a Cloudflare D1 database and replace the placeholder database ID in `worker/wrangler.jsonc`.
6. Set `PUBLIC_BASE_URL`, `APP_TIME_ZONE`, and the package name in `worker/wrangler.jsonc`.
7. Provision Worker secrets with Wrangler. Required secrets are listed in `worker/.dev.vars.example`.
8. Copy `android/local.properties.example` to `android/local.properties`, retain your Android SDK path, and set your own backend URL and app API token.
9. Apply the D1 migration, deploy the Worker, then build the Android app.

Useful commands:

```powershell
cd worker
npm install
npm run types
npm test
npm run migrate:remote
npm run deploy

cd ..\android
.\gradlew.bat assembleDebug lintDebug
```

The committed `wrangler.jsonc` is a template. Its placeholder D1 ID and example URL must be replaced before deployment.

## Security model

- Bank credentials are entered only in Plaid Link or the bank's OAuth page.
- Plaid secrets and permanent access tokens never enter the mobile app.
- Plaid access tokens are encrypted before database storage.
- Budget API routes require a bearer token.
- Plaid webhook requests use a separate unguessable webhook secret.
- Local properties, `.env` files, Wrangler state, databases, exports, and provisioning caches are ignored by Git.
- A mobile bearer token can be extracted from a distributed APK or IPA. This template is intended for a private, single-user deployment—not a public multi-user financial service.

Review [SECURITY.md](SECURITY.md) before connecting real accounts.

## iPhone handoff

The backend is platform-neutral. An iPhone client should reuse the API and budgeting behavior rather than translating Android UI classes line by line. See [IOS_HANDOFF.md](IOS_HANDOFF.md) for the endpoint map, data models, Plaid Link flow, and a practical SwiftUI implementation sequence.

## Repository boundary

Do not commit any of the following:

- Plaid client IDs or secrets
- Plaid access or public tokens
- application bearer tokens
- encryption keys or webhook secrets
- D1 exports, SQLite databases, CSV/XLSX exports, or screenshots containing financial data
- production account IDs, database IDs, phone identifiers, or custom domains you want to keep private

The default budgets are all zero. Each installation should create its own categories and monthly amounts after deployment.

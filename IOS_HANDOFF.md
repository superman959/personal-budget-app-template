# iOS Handoff

The Cloudflare Worker is the source of truth. Build the iPhone version as a SwiftUI client for the same API; do not put Plaid secrets or permanent access tokens in the app.

## Recommended stack

- SwiftUI for screens and navigation
- `URLSession` with `async/await` for API calls
- Plaid LinkKit for institution connection
- Keychain for the revocable app API token
- A small Codable disk cache for offline dashboard, transaction, and subscription snapshots
- BackgroundTasks for best-effort refresh; Plaid webhooks remain the primary server-side update path
- UserNotifications for category, weekly, and subscription alerts

## API contract

All `/api/*` routes require `Authorization: Bearer <APP_API_TOKEN>` unless noted.

| Method | Route | Purpose |
|---|---|---|
| GET | `/health` | Public minimal health check |
| POST | `/api/link-token` | Create a Plaid Link token |
| POST | `/api/exchange-public-token` | Exchange Link's public token on the backend |
| GET | `/api/connections` | List connected Plaid Items |
| POST | `/api/sync` | Request an immediate incremental sync |
| GET | `/api/dashboard?year=YYYY&month=M` | Monthly/year summary, categories, accounts, and recent transactions |
| GET | `/api/transactions?year=YYYY&month=M&filter=all` | Activity list; filters include `review`, `spending`, `income`, and `transfers` |
| PATCH | `/api/transactions/{id}` | Save a category/kind override for one transaction |
| PUT | `/api/budgets` | Update one category target for a month |
| GET | `/api/subscriptions` | Detected recurring charges and renewal estimates |
| GET | `/api/weekly-summary` | Weekly notification payload |

Plaid webhook handling is backend-only. The iPhone app never calls the webhook endpoint.

## Screen parity

1. Today: month plan, spent, income, remaining, category pace, and recent activity.
2. Activity: filters, empty-state explanation, and transaction correction sheet.
3. Budget: editable category targets.
4. Subscriptions: monthly estimate, next renewal, confidence, and occurrence count.
5. Accounts: institutions, balances, sync state, and Link entry point.

## Important behavior

- Credit-card payments and movements between owned accounts are neutral, not expenses.
- Purchases are counted on their purchase/authorized date when available.
- Refunds reduce the original spending category.
- Review contains only unresolved posted transactions. An empty list means nothing currently needs attention.
- A transaction correction currently affects only that transaction; merchant learning is not implemented yet.

## Suggested implementation sequence

1. Generate Codable models from captured **synthetic** API fixtures.
2. Build an authenticated API client and offline cache.
3. Implement Today and Activity.
4. Add the correction and budget-edit flows.
5. Integrate LinkKit using `/api/link-token` and `/api/exchange-public-token`.
6. Add Subscriptions and notifications.
7. Verify double-counting rules with backend tests and an iPhone simulator.
8. Test on a physical iPhone before distributing.

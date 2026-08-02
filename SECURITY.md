# Security Notes

This project handles sensitive financial metadata. Treat a deployment as private infrastructure.

## Never commit

- Plaid secrets, access tokens, or public tokens
- `APP_API_TOKEN`, `TOKEN_ENCRYPTION_KEY`, or `PLAID_WEBHOOK_SECRET`
- `.env`, `.dev.vars`, Android local properties, databases, exports, or financial screenshots

## Deployment expectations

- Use a separate Plaid account and backend for each independent owner.
- Use HTTPS only in production.
- Generate long random secrets and rotate any value disclosed in chat, logs, screenshots, or source control.
- Keep the one-time migration token disabled after migration.
- Limit Cloudflare and GitHub account access and enable multi-factor authentication.
- Review logs so transaction descriptions and tokens are not recorded.

## Mobile boundary

The Android or iOS app must never contain a Plaid secret or Plaid access token. The app bearer token is revocable but is not suitable as multi-user authentication because a determined person can extract it from a binary. Add real user authentication and per-user authorization before turning this into a public service.

## Reporting

Use the repository's private security-reporting channel rather than opening a public issue containing sensitive information.

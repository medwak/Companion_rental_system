# CompanionLink

Website + Android app where clients request platonic companionship for a set duration and rate the service afterwards.

## Structure
- `db/schema.sql` PostgreSQL schema (users, companion profiles, bookings, reviews, messages, reports)
- `api/` PHP REST API (single `index.php` router, bearer-token auth)
- `public/` Website (vanilla JS single-page app)
- `android/` Android app (Kotlin, Jetpack Compose, Retrofit)

## Run the backend + website
```bash
createdb companionlink
psql companionlink < db/schema.sql
export DB_DSN="pgsql:host=localhost;dbname=companionlink" DB_USER=postgres DB_PASS=postgres
```
Serve `public/` at `/` and `api/` at `/api` (Apache with `.htaccess`, or the PHP dev server below):
```bash
# quick dev setup: website on :8000, API under /api via a router
php -S localhost:8000 -t . dev-router.php
```
The website calls `/api` by default. To point elsewhere, set `window.COMPANIONLINK_API` before `app.js` loads.

To make an admin (for ID verification / suspending users):
```sql
UPDATE users SET role = 'admin' WHERE email = 'you@example.com';
```
Then `POST /api/admin/users/{id}/verify` or `/suspend` with the admin's bearer token.

## Run the Android app
Open `android/` in Android Studio. The API base URL is in `app/build.gradle.kts` (`API_BASE`);
`10.0.2.2` reaches your computer from the emulator. Use HTTPS and remove `usesCleartextTraffic` in production.

## Booking flow
1. Client searches companions, sends a request (date/time, 1-12 hours, activity, public meeting place).
2. Companion accepts or declines; either side can cancel. Overlapping accepted bookings are rejected.
3. After the meeting, the client marks it completed and rates 1-5 with an optional comment.
4. Ratings update the companion's average shown in search.

## Before going live
- Payments: not included. Add M-Pesa (Daraja STK push) and hold funds until completion.
- Identity verification: admin verify flag exists; add real ID/selfie checks.
- Rate-limit auth endpoints, require HTTPS, add email/phone verification.
- Keep the platonic-only policy explicit in your terms, and moderate reports.

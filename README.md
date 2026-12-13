# HOTEL-BOOKING-SIMULATOR

## Group Members

For each member's assigned defense explanation, see [Defense explanation assignments](docs/defense-assignments.md).

# LuxeStay — hotel booking system

The project contains an older Django booking simulator and a newer hotel booking system. The simulator remains available on port 8000. The system uses a React frontend, Django for public catalog and booking endpoints, Spring Boot for authentication and remaining customer/staff operations during the backend migration, and PostgreSQL for shared booking data.

## Run locally

1. Install Python 3.10 or newer.
2. Optionally create a virtual environment:

   ```powershell
   python -m venv .venv
   .\.venv\Scripts\Activate.ps1
   ```

3. Install Django and start the server:

   ```powershell
   python -m pip install -r requirements.txt
   python manage.py runserver

   cd .\LuxeStay
python manage.py runserver
   ```

4. Visit http://127.0.0.1:8000.

## Simulator behavior

- Search, price filters, sort order, dates, guest counts, and room counts stay in the navigation flow.
- The simulator includes 19 fictional properties in the Philippines, with three fictional room types each. Rates are sample PHP amounts.
- Deluxe rooms add 10% on Friday and Saturday nights. No fees or taxes are modeled.
- The reservation form asks for dates and guest counts only. It does not ask for names, email addresses, or payment details.
- Booking summaries are held in a Django signed-cookie session for up to seven days. Signed cookies are not encrypted, so the app must not store sensitive guest data.
- A process-local in-memory hold models overlapping availability for up to seven days. Restarting the server clears those holds. It is not real or persistent inventory.
- Reservation forms use one-time submission tokens to prevent accidental duplicate estimates.
- No database, hotel API, email service, or payment provider is configured.

Hotel photography is loaded from Unsplash and requires an internet connection. Typography uses system font stacks, so the interface remains readable offline.

`DJANGO_SECRET_KEY`, `DJANGO_DEBUG`, and `DJANGO_ALLOWED_HOSTS` can be set as environment variables. The defaults are for local classroom development only; use a private secret key and disable debug mode for any deployment.

## Project structure

```text
backend/django_api/catalog_api/ # Django catalog, availability and public booking API
backend/src/    # Spring Boot authentication and remaining customer/staff API
booking/       # Fictional hotel, room, price and reservation simulator rules
luxestay/      # Django settings and URL configuration
templates/     # Search, property, booking and confirmation pages
static/        # LuxeStay styles and vanilla JavaScript
manage.py
requirements.txt
```

Run the simulator checks with `python manage.py test booking`.

## New booking system (Modules 1–6 in progress)

The original Django simulator remains available at `http://127.0.0.1:8000`. The new hotel booking system is being built alongside it under `backend/` and `frontend/`.

### Run all new services with Docker Compose

Install Docker Desktop with the WSL 2 backend, make sure WSL is installed and up to date, and start Docker Desktop. If Windows reports that WSL is missing, open PowerShell as Administrator, run `wsl --install`, then restart Windows when prompted. Update WSL with `wsl --update` when needed. Docker requires WSL 2.1.5 or newer for its WSL 2 backend; see the [Docker WSL requirements](https://docs.docker.com/desktop/features/wsl/best-practices/) and [Microsoft WSL installation guide](https://learn.microsoft.com/en-us/windows/wsl/setup/environment).

Run these commands from the project root. Create `.env` from the example only if you do not already have a local `.env` file, so existing settings are preserved:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
docker compose up --build
```

Open `http://localhost:5173`; Django is also available directly at `http://localhost:8081` and Spring Boot at `http://localhost:8080`. The frontend proxy sends catalog and public booking routes to Django; authentication and the remaining account/customer/staff operations still go to Spring Boot. Flyway creates the shared schema when Spring starts. The room catalog remains empty until hotel and room records are configured; no sample availability is fabricated. Configure PayMongo, SMTP, Semaphore, JWT, and Google OAuth values in `.env` for those services.

Staff and admin accounts must be provisioned by a trusted operator; public signup only creates customer accounts. Staff can use `/admin` for reservation operations and support requests. Higher-priced date changes use a separate GCash checkout and apply only after webhook confirmation.

An operator can add a room without an admin account using Django's `add_room` management command. It inserts the room, required photo and illustrated bed setup, amenities, and a physical room unit in one database transaction. Run `docker compose exec backend python manage.py add_room --help` to see all required fields.

To create the first admin after PostgreSQL is running, use an interactive terminal so the password is not echoed or stored in `.env`:

```powershell
docker compose run --rm -it spring_backend --provision-admin
```

The command prompts for a new email and password, creates an already verified `ADMIN` account only when that email is unused, then exits. It will not promote or overwrite an existing customer account. Start the normal stack afterward with `docker compose up --build` and sign in through the admin page.

### Start the API database

To run just the database separately, from the project root run:

```powershell
docker compose up -d postgres
```

Install Maven 3.9+ and Java 17+, then:

```powershell
cd backend
mvn spring-boot:run
```

Flyway applies the current database migrations on startup. PostgreSQL defaults are for local development only; set `POSTGRES_PASSWORD` before running Compose outside a local machine.

Room photos can be entered as HTTPS URLs or uploaded from the admin room editor. Uploads use Cloudinary; set `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, and `CLOUDINARY_API_SECRET` for the backend. The server accepts JPEG, PNG, and WebP files up to 8 MB. The Cloudinary secret stays server-side.

To enable room access codes, set `ACCESS_CODE_ENABLED=true` and provide `ROOM_ACCESS_ENCRYPTION_KEY` as a base64-encoded random 32-byte key. Codes are created only for paid bookings. The default hotel check-in/check-out times are 3:00 PM and 11:00 AM in `Asia/Manila`; admins should set the actual hotel times in operations settings. These times control code validity and when a stay completes. Because a smart-lock provider is not part of the MVP integration, staff must open **Room access code provisioning** during the configured release window, program the code and exact validity period on the physical lock, then confirm provisioning. The app does not send a code to the guest until staff confirm it is set. Cancellation, rescheduling, early checkout, and scheduled stay completion create physical lock tasks for staff; cancelled codes are immediately revoked in the app, while outstanding lock changes remain visible until staff complete them. Code reveal, setup, and lock-task completion are recorded in the audit log. Completed task ciphertext is erased. Keep the encryption key backed up securely; losing it makes existing encrypted codes unreadable.

Authentication includes email/password and Google sign-in, rotating HttpOnly refresh cookies, single-use password reset links, and masked-email recovery through SMS OTP. Set `AUTH_JWT_SECRET` to base64-encoded random key material (at least 32 bytes), `AUTH_OTP_PEPPER`, `GOOGLE_CLIENT_ID`, and `VITE_GOOGLE_CLIENT_ID`; set `AUTH_COOKIE_SECURE=true` in HTTPS deployments. Set SMTP and Semaphore credentials to deliver recovery messages. Staff/admin accounts must be provisioned by trusted operators; public signup creates customer accounts only.

The customer dashboard links prior bookings only after email verification, conditionally reveals paid room/access details, shows server-calculated cancellation refund previews, and offers cancellation, date changes, and owner-only PDF receipts. Higher-priced date changes use a separate GCash checkout and only apply after the signed webhook confirms payment. PayMongo refunds are queued and processed asynchronously; configure the signed `payment.refund.updated` webhook event too.

### Start the frontend

In another terminal:

```powershell
cd frontend
npm install
npm run dev
```

Open `http://localhost:5173`. Vite proxies `/api` calls to `http://localhost:8080`. The frontend is an installable PWA shell. The catalog will show an empty state until hotel and room inventory are configured; Module 1 intentionally includes no fabricated hotel, room, or availability data. The room catalog API is `GET /api/v1/rooms`; hotel information is `GET /api/v1/hotel`; availability is `GET /api/v1/rooms/{slug}/availability?from=YYYY-MM-DD&to=YYYY-MM-DD`.

### Module 2: booking and online payment

The public quote (`GET /api/v1/bookings/quote`), reservation creation (`POST /api/v1/bookings`), and booking status (`GET /api/v1/bookings/{reference}/status`) endpoints now run in Django against the shared PostgreSQL schema. Payment webhooks and account, customer, and staff booking operations remain on Spring Boot during the staged migration.

Set the payment credentials only in the local environment. Use a PayMongo **test-mode** secret while developing. The endpoint signing secret is separate from the API key:

```powershell
$env:PAYMONGO_SECRET_KEY = "sk_test_your_test_key"
$env:PAYMONGO_WEBHOOK_SECRET = "your_webhook_signing_secret"
$env:APP_BOOKING_STATUS_SECRET = "a-random-secret-with-at-least-32-characters"
```

Then restart the API. In PayMongo's dashboard, register `https://your-public-host/api/v1/webhooks/paymongo` for the `checkout_session.payment.paid` event. PayMongo requires a public HTTPS URL for webhook delivery; local-only `localhost` is not reachable by its servers. Do not commit real keys or endpoint secrets.

Online checkout supports GCash, Maya, GrabPay, and cards through PayMongo v2 and treats the signed webhook as the source of truth. Enabled methods depend on PayMongo account configuration. The success redirect only opens a status page. Cash reservations remain pending for a configurable hold (two hours by default) until staff verification. If a PayMongo payment is still processing when its hold expires, the system keeps the room blocked and retries session expiry rather than releasing it unsafely. Higher-priced date changes use a separate GCash checkout and apply only after the signed webhook confirms payment.

### Module 1 and 2 verification plan

- API checks: empty catalog, active room filters, booking quote values, consent, date and capacity validation, full amount consistency, and opaque token access control.
- Availability checks: `[check-in, check-out)` boundaries, adjacent stays, overlapping blocks, bookings, and one same physical unit across every night.
- Early-checkout unit checks: zero-refund default, configured unused-night percentage, date validation, refund cap, history persistence, and normal refund queuing.
- Concurrency integration checks on PostgreSQL: two overlapping requests for the final unit cannot both create active holds; the exclusion constraint remains the final guard.
- Payment tests: valid/invalid PayMongo signatures against raw bytes, duplicate event handling, paid amount/currency verification, idempotent booking replay, payment return without webhook remaining pending, late payment, session expiry, and cash hold expiry.
- UI checks: booking quote and unavailable states, required contact/consent fields, GCash redirect, cash hold status, and asynchronous confirmation polling.

Verification status: backend main and test sources compiled with JDK 19 after the latest backend changes. The three-case PayMongo signature test passed in an earlier check but was not rerun after the payment-audit changes. The frontend's 9 UI tests, lint, and production build passed before those backend-only changes. The full backend unit suite was not rerun. PostgreSQL concurrency and Flyway migration checks, including migration V21, have not been exercised against PostgreSQL in this environment. A live checkout also needs PayMongo test credentials and a public HTTPS webhook endpoint. Cloudinary uploads and access-code encryption both require the environment variables described above.


# LuxeStay booking system: architecture and assumptions

## Architecture

The new application lives beside the existing Django simulator. The simulator remains unchanged; `frontend/` is a mobile-first React + strict TypeScript PWA, and `backend/` is a Java 17+ Spring Boot REST API. PostgreSQL is the source of truth. The frontend calls a versioned JSON API and never decides booking availability, prices, refunds, or payment state. Flyway owns schema changes. Docker Compose runs PostgreSQL locally.

Authentication uses BCrypt password hashes, signed 15-minute HS256 access JWTs, and rotating 30-day random refresh tokens in HttpOnly SameSite cookies. Refresh tokens and recovery tokens are stored hashed; password reset links are single use. Google ID tokens are verified server-side against Google's tokeninfo endpoint and the configured client audience. Recovery and login rate limits are database-backed for multi-instance enforcement. Roles are `CUSTOMER`, `STAFF`, and `ADMIN`; public signup can create only customer accounts.

Production boundaries are explicit: payment gateway callbacks are verified server-side; secrets remain in environment variables; timestamps are UTC while hotel business dates use `Asia/Manila`; room access details are encrypted at rest and withheld until authorized. The API is built in modules: rooms and availability, booking/payment, notifications/access delivery, identity, customer booking management, and staff/admin workflows.

## Assumptions and decisions

- This is initially one Cebu hotel. Hotel profile, exact address, coordinates, room data, prices, contact details, and photos are configuration data; none were provided, so no real details are fabricated.
- Availability is per physical room unit. A room type can have multiple units; a unit is unavailable when a maintenance block or active booking overlaps the requested stay. Dates use the half-open interval `[check-in, check-out)`.
- The public calendar considers physical units, maintenance/private-use blocks, booking holds and confirmed reservations.
- The public catalog and availability endpoints are read-only; staff inventory administration requires a staff role. The app shows an empty state if the database has no configured rooms.
- Payment gateway assumption for the next module: PayMongo, behind an adapter so Xendit can be substituted. No live payment processing is enabled here.
- PHP amounts use `NUMERIC(12,2)`. Guest PII and access credentials are outside this first module.
- PostgreSQL exclusion constraints and inventory-row locks protect active bookings; reschedule date holds are also checked during catalog, booking, admin blocking, and webhook confirmation paths.

## Project layout

```text
LuxeStay/
├── backend/                 Spring Boot API and Flyway migrations
├── frontend/                React + TypeScript PWA
├── docs/                    Architecture and API contract
├── booking/, luxestay/       Existing Django simulator (preserved)
├── templates/, static/       Existing simulator assets (preserved)
└── compose.yaml              Local PostgreSQL
```

The main application layers are organized as follows:

```text
frontend/src/                 Pages, API client, hotel-date helpers, styles, and UI tests
backend/src/main/java/ph/luxestay/api/
├── config/                   Security, CORS, and provider configuration
├── controller/               Versioned REST endpoints and error mapping
├── dto/                      Typed request and response contracts
├── model/                    JPA entities and domain statuses
├── repository/               Persistence queries and locking
└── service/                  Booking, availability, payment, and policy rules
backend/src/main/resources/db/migration/   Ordered Flyway SQL migrations
backend/src/test/java/        JUnit unit and service tests
```

## Module 3: notifications and room access

Successful GCash confirmation inserts email and SMS jobs in the same database transaction as the booking/payment state change. A scheduled worker claims jobs, sends through SMTP and Semaphore, and retries failures with capped exponential backoff. The outbox is unique per booking/channel/template; it stores the recipient and template metadata, not rendered message bodies or access codes. Provider credentials are environment variables. Semaphore uses its official `POST https://api.semaphore.co/api/v4/messages` endpoint.

Room passcodes are deliberately fail-closed. `ACCESS_CODE_ENABLED` defaults to false. When enabled, the backend generates an 8-digit random code, stores only AES-GCM ciphertext (key is a base64-encoded 32-byte `ROOM_ACCESS_ENCRYPTION_KEY`), and schedules release before hotel-local check-in. Check-in and check-out times are configurable; defaults are 15:00 and 11:00 in `Asia/Manila`. Since a smart-lock API is not included in the MVP, staff manually set the code and its exact validity period on the physical lock. The staff workspace reveals codes only during the release window for paid, active bookings; reveal and setup confirmation are audited. The scheduler will not release a code to customers until staff mark the lock setup complete. Cancellation, rescheduling, early checkout, and scheduled stay completion enqueue encrypted physical-lock tasks to remove an obsolete code or update its expiry. Application access is revoked or shortened transactionally; task completion erases its stored ciphertext. A provider integration is still needed for automatic physical revocation. A lifecycle job marks active stays complete after hotel checkout time and revokes any application-side access.

SMTP and Semaphore credentials are absent by default. Booking notification jobs remain queued and retry until providers are configured. Use `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_AUTH`, `SMTP_STARTTLS`, `MAIL_FROM`, `SEMAPHORE_API_KEY`, and optionally `SEMAPHORE_SENDER_NAME` in the private environment file. Never commit those values.

## Full MVP data model

| Table | Purpose / important fields |
|---|---|
| `hotel` | Single hotel profile; name, description, address, coordinates, contact, timezone |
| `app_user` | Customer/staff identity; email, phone, password hash, role, Google subject, consent timestamps |
| `password_reset_token` | Hashed, single-use token with expiry |
| `room` | Room type, slug, description, capacity, PHP nightly rate, active flag |
| `room_image` | Room gallery URL, alt text, sort order, optional storage provider and asset ID |
| `room_amenity` | Room amenities displayed in the catalog |
| `bed_configuration` | Bed type/size, count and optional illustration URL per room type |
| `room_unit` | Physical unit / room number; number is never exposed before paid confirmation |
| `blocked_date` | Unit-specific maintenance/private block, date range, staff reason |
| `booking` | User, unit, check-in/out, guests, price snapshot, status and cancellation fields |
| `booking_payment` | Gateway, method, captured amount, status and provider references |
| `payment_webhook_event` | Unique provider event ID, verified processing status and timestamps |
| `payment_audit_log` | Append-only payment events with provider references, amount, actor and safe detail codes |
| `refund` | Payment, amount, reason, provider reference and status |
| `cancellation_policy` | Configurable refund tiers and effective dates |
| `operational_policy` | Cash hold, passcode release window, hotel-local check-in/out times, and early-checkout policy |
| `peak_season_rule` | Date range overrides for cancellation/reschedule policy |
| `reschedule_history` | Previous/new dates, price delta, actor and timestamp |
| `reschedule_adjustment` | Pending GCash difference checkout, target date hold, expiry and provider payment reference |
| `access_credential` | Encrypted passcode, release/expiry times, manual provisioning timestamp, revoked flag; no plaintext logging |
| `physical_lock_action` | Encrypted copy of an obsolete code with remove/expiry-update instruction; ciphertext erased at completion |
| `booking_check_in` | ID category and staff verification/check-in timestamps; ID number and image are never stored |
| `support_ticket`, `support_ticket_message` | Customer support thread and staff replies |
| `notification` | Channel, template, delivery state and safe metadata |
| `audit_log` | Actor, action, target, timestamp, reason and redacted metadata |

Module 1 creates the hotel, room, image, bed, physical-unit and blocked-date tables. Module 2 adds booking, payment, and webhook-event records. `btree_gist` backs a PostgreSQL exclusion constraint on each room unit and the `[check-in, check-out)` date range while a booking is pending, confirmed, or rescheduled. The API also locks a room type's inventory rows and rechecks blocks/bookings in one transaction before creating a hold. Admins can enter HTTPS image URLs or upload JPEG, PNG, and WebP photos to Cloudinary; credentials stay in the backend environment and images are limited to 8 MB.

GCash is paid in full in this first payment slice; a deposit percentage is not configured yet. Cash bookings receive a configurable pending hold (default two hours) and require staff confirmation. Pending PayMongo sessions are explicitly expired before inventory is released. If PayMongo reports a payment in progress, expiry is retried and the hold is extended so another guest cannot take the unit prematurely. Access-code generation remains disabled until a safe door-code provisioning integration is configured.

## Test plan

Run the frontend suite and production build from `frontend/` with `npm test` and `npm run build`. Run backend unit and service tests from `backend/` with `mvn test` using Java 17 or newer. The current catalog coverage checks inventory across multiple physical units, per-night availability with an exclusive checkout date, empty inventory, the calendar's open/unavailable styling, and Asia/Manila date arithmetic.

Before production, add or run PostgreSQL-backed integration coverage for Flyway schema validation, date-block overlap, simultaneous booking attempts, pending-hold expiry, and rescheduling conflicts. Payment coverage must verify webhook signatures, duplicate event idempotency, amount/currency mismatches, and refund retries. Lifecycle coverage must exercise cancellation idempotency, refund tiers and peak-season overrides, room-code release timing and revocation, account recovery limits, and staff authorization. Frontend coverage should include accessible loading, error, and empty states, and should confirm the server—not the browser—controls quotes and availability.

## Phase 2 roadmap (not implemented)

- Multilingual customer-service assistant in English, Tagalog, and Bisaya, with authenticated booking checks before revealing any room or access details.
- Room recommender for group size, nights, capacity, and bed configuration.
- Admin-only demand and seasonal pricing suggestions; staff make the final pricing decision.
- Room review summaries.
- Later options: promo codes, customer reviews and ratings, a smart-lock provider integration, Messenger notifications, and multi-property support.

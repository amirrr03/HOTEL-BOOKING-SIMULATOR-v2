# REST API contract (v1)

All dates are ISO `YYYY-MM-DD`; check-out is exclusive. All money is PHP. Error responses use `{ "code": "...", "message": "..." }`.

## Module 1: rooms and availability

### `GET /api/v1/hotel`

Returns the configured hotel profile. If no profile exists, returns `404 HOTEL_NOT_CONFIGURED`; no invented address or map pin is returned.

### `GET /api/v1/rooms?checkIn=2026-12-01&checkOut=2026-12-03&guests=2&maxPrice=5000`

Filters active room types by guests, nightly price, and availability when dates are supplied. Dates must be supplied together.

```json
[
  {
    "id": "uuid",
    "slug": "deluxe-queen",
    "name": "Deluxe Queen",
    "description": "...",
    "maxGuests": 2,
    "pricePerNight": 2500.00,
    "images": [{ "url": "https://...", "altText": "Queen bed", "sortOrder": 0 }],
    "beds": [{ "bedType": "QUEEN", "size": "QUEEN", "count": 1, "illustrationUrl": "https://..." }],
    "available": true
  }
]
```

Without dates, `available` is omitted. Empty inventory returns `200 []`.

An active room must have at least one room photo and a bed configuration with an illustration. Create rooms as inactive, add the required catalog content, then activate them. Staff must add a replacement photo or deactivate the room before removing its last photo.

### `GET /api/v1/rooms/{slug}`

Returns room detail, photos, bed configurations, capacity, and nightly rate; `404 ROOM_NOT_FOUND` for unknown/inactive rooms.

### `GET /api/v1/rooms/{slug}/availability?from=2026-12-01&to=2027-01-01`

Returns one status per night, without revealing guest identity or booking details:

```json
{ "roomSlug": "deluxe-queen", "from": "2026-12-01", "to": "2027-01-01", "days": [{ "date": "2026-12-01", "available": true }] }
```

Availability includes maintenance blocks and `PENDING`, `CONFIRMED`, or `RESCHEDULED` bookings. A stay is available only if one physical unit is free for every night.

## Module 2: booking and online payment

### `GET /api/v1/bookings/quote?roomSlug=deluxe-queen&checkIn=2026-12-01&checkOut=2026-12-03&guests=2`

Calculates the PHP total on the server and checks the full date range. Quote results are advisory; reservation creation repeats the inventory check in a transaction.

```json
{ "roomSlug": "deluxe-queen", "roomName": "Deluxe Queen", "checkIn": "2026-12-01", "checkOut": "2026-12-03", "guests": 2, "nights": 2, "pricePerNight": 2500.00, "totalAmount": 5000.00, "available": true }
```

### `POST /api/v1/bookings`

Requires an `Idempotency-Key` header (a fresh UUID per booking submission). The server checks capacity, consent, current price, and inventory; assigns a physical room unit and creates a two-hour pending hold. Check-out is exclusive; booking stays are limited to 30 nights.

```json
{
  "roomSlug": "deluxe-queen", "checkIn": "2026-12-01", "checkOut": "2026-12-03", "guests": 2,
  "guestName": "Alex Guest", "guestEmail": "alex@example.com", "guestPhone": "+639171234567",
  "expectedTotal": 5000.00, "paymentMethod": "GCASH", "privacyAccepted": true, "termsAccepted": true
}
```

The response contains the server-calculated total and a `statusAccessToken`. Keep that token private; it is a capability token used to read this booking's limited status. For GCash, Maya, GrabPay, or card, `checkoutUrl` is a PayMongo hosted checkout URL. For cash, no checkout URL is returned; the hold remains pending until staff confirm payment or it expires. The PayMongo return URL carries the token in the browser fragment so it is not sent in HTTP requests or proxy access logs.

```json
{
  "reference": "LXS-91A2BC3D4E5F6789", "bookingStatus": "PENDING", "paymentStatus": "PENDING",
  "paymentMethod": "GCASH", "roomName": "Deluxe Queen", "checkIn": "2026-12-01", "checkOut": "2026-12-03",
  "guests": 2, "nights": 2, "pricePerNight": 2500.00, "totalAmount": 5000.00,
  "holdExpiresAt": "2026-11-30T02:00:00Z", "checkoutUrl": "https://checkout.paymongo.com/...",
  "statusAccessToken": "..."
}
```

Reusing the same idempotency key with the same request returns its reservation; reusing it for different details returns `409 IDEMPOTENCY_KEY_REUSED`. A conflicting stay returns `409 ROOM_UNAVAILABLE`; a changed rate returns `409 PRICE_CHANGED`.

### `GET /api/v1/bookings/{reference}/status`

Send `X-Booking-Token: <statusAccessToken>` from the response to creation. The endpoint returns booking/payment status, dates, room type, total, and hold expiry; it never returns a room number, guest details, or passcode.

### `POST /api/v1/webhooks/paymongo`

Subscribes to `checkout_session.payment.paid`. The API verifies the `Paymongo-Signature` (or `X-Paymongo-Signature`) HMAC against the raw request body before parsing, inserts the provider event ID once, verifies test/live mode, reference, currency and amount, and confirms the booking transactionally. Browser redirects never confirm a payment. Mismatched PHP captures stay unconfirmed and queue an idempotent refund for the exact captured amount; captures reported in another currency stay pending staff review and are not sent to the PHP refund worker.

## Module 4: authentication and recovery

All auth routes are under `/api/v1/auth`. Access JWTs expire after 15 minutes. The rotating 30-day refresh token is sent only as an HttpOnly, SameSite=Strict cookie; the API stores its SHA-256 hash. Customer registration always assigns the `CUSTOMER` role. Staff/admin accounts must be provisioned by trusted operators and cannot self-register.

### `POST /api/v1/auth/register`

`{ "email": "alex@example.com", "password": "at-least-12-characters", "phone": "+639171234567" }` returns an access token and user record; refresh token is set as a cookie.

### `POST /api/v1/auth/login` and `POST /api/v1/auth/google`

Email/password login accepts `{ "email": "alex@example.com", "password": "..." }`. Google sign-in accepts `{ "idToken": "..." }`; the API validates the token with Google's tokeninfo endpoint, checks the configured OAuth audience, verified email, issuer, and expiry. Both return the same response and refresh cookie as registration.

### `POST /api/v1/auth/refresh`, `/logout`, and `GET /me`

Refresh rotates the HttpOnly cookie and returns a new access JWT. Logout revokes the current refresh token and clears the cookie. `/me` requires `Authorization: Bearer <accessToken>`.

### `POST /api/v1/auth/forgot-password` and `/reset-password`

Forgot password always returns a generic response to avoid account enumeration. If the email exists, a single-use 30-minute link is sent. Reset accepts `{ "token": "...", "newPassword": "..." }`, consumes the token, and revokes all existing refresh sessions.

### `POST /api/v1/auth/forgot-email` and `/forgot-email/verify`

Recovery starts with `{ "phone": "+639171234567" }` and returns a generic message plus `challengeId`. A 6-digit code is sent only when the phone is registered. Verify with `{ "challengeId": "...", "code": "123456" }`; success returns masked email addresses only. Codes expire after five minutes and allow at most five attempts.

### `DELETE /api/v1/me/account`

Requires the current customer access token and `{ "confirmationEmail": "alex@example.com" }`. The supplied email must match the signed-in account. The request is rejected while the customer has active reservations, pending payment/refund/date-change processing, or open support tickets. On success, credentials and the account are deleted, support conversations and notification/access-code contact records are removed, and historical booking contact details are anonymized. Payment, refund, booking, and audit records remain without the customer's contact details. Subsequent access tokens are rejected because the JWT validator checks that the account still exists and is enabled.

Login and recovery limits are stored in PostgreSQL so they apply across API instances. All auth API errors follow `{ "code": "...", "message": "..." }`.

Password accounts receive a 24-hour email verification link; `POST /api/v1/auth/verify-email` accepts `{ "token": "..." }`. `POST /api/v1/auth/resend-verification` accepts an email and returns a generic message. Verified email ownership is required before linking older guest reservations to a dashboard.

## Module 5: customer bookings and cancellation/refund

### `GET /api/v1/me/bookings` and `POST /api/v1/me/bookings/claim`

Both require a bearer access token. Claim links unowned bookings whose guest email matches the signed-in account only after the account email has been verified. The list reveals a room number only for paid, confirmed stays; the passcode is included only during its encrypted credential's active release window. Cancelled bookings never expose room or passcode.

### `GET /api/v1/me/notifications` and `PATCH /api/v1/me/notifications/{id}/read`

The authenticated customer inbox returns up to 100 recent booking confirmations, room number notices, cancellations, refund updates, reschedules, and access-code-ready alerts. The inbox never contains an access code; the customer must open My bookings, where access remains subject to the paid and release-window checks.

### `GET /api/v1/me/bookings/{reference}/cancellation-preview` and `POST /api/v1/me/bookings/{reference}/cancel`

Preview returns the policy-calculated refund and non-refundable amount. Cancellation accepts `{ "reason": "..." }`; duplicate requests are idempotent. A pending PayMongo checkout must first be confirmed expired; uncertain payment sessions keep the room hold in place. Refund jobs use PayMongo's refund API with a persistent idempotency key, and signed `payment.refund.updated` events update the refund/payment record.

### `GET /api/v1/me/bookings/{reference}/early-checkout-preview?checkOut=2026-11-24` and `POST /api/v1/me/bookings/{reference}/early-checkout`

These owner-only routes let a guest shorten an already-started, paid stay. The preview reports unused nights and the refund calculated from the hotel's early-checkout percentage. The write repeats validation, records the old and new checkout dates, releases the remaining unit nights, updates any active access credential expiry, and queues an eligible refund through the normal refund worker. The default percentage is 0% (no automatic refund); an administrator can configure 0–100% under operational settings. Refunds are capped by the remaining captured payment.

### `GET /api/v1/me/bookings/{reference}/receipt.pdf`

Downloads an owner-authorized PDF receipt containing the room, dates, payment status, total, and processed refunds.

### `GET /api/v1/me/bookings/{reference}/reschedule-preview?checkIn=2026-12-10&checkOut=2026-12-12` and `POST /api/v1/me/bookings/{reference}/reschedule`

The preview rechecks the configured window, included change count, current unit availability, and server-calculated price. The write repeats the checks while holding inventory locks. Equal-price changes apply immediately; a lower-price difference is queued for refund. A higher-price change creates a separate PayMongo GCash checkout and a pending date hold. The current dates remain active until the signed paid webhook verifies the checkout reference, PHP amount, session, and current availability. If those dates can no longer be applied, the captured difference is routed to an idempotent refund. Pending checkouts appear on the customer dashboard and expire through a scheduled reconciliation job.

## Module 6: staff operations and support

All `/api/v1/admin/**` operations require `ADMIN`; `/api/v1/staff/**` operations accept `STAFF` and `ADMIN`. Mutations are recorded in `admin_audit_log`.

- `GET/POST /api/v1/admin/rooms`, `PUT /api/v1/admin/rooms/{id}`, and `GET/POST /api/v1/admin/rooms/{id}/units` manage room catalog records and physical units.
- `POST /api/v1/admin/rooms/{id}/images`, `POST /api/v1/admin/rooms/{id}/images/upload`, `/amenities`, and `/beds` add catalog details; image and amenity delete endpoints are available. Image URLs must be HTTPS or same-site paths. Multipart uploads accept JPEG, PNG, or WebP up to 8 MB and require Cloudinary credentials; uploaded assets are removed from Cloudinary when deleted through the API.
- `GET/POST/PUT /api/v1/admin/hotel` manages the hotel profile and coordinates used for the map and directions link.
- `POST /api/v1/admin/units/{id}/blocks` and `DELETE /api/v1/admin/blocks/{id}` block inventory dates; active bookings cannot be blocked.
- `GET /api/v1/admin/bookings`, `POST /api/v1/admin/bookings/{reference}/confirm-cash`, and `POST /api/v1/admin/bookings/{reference}/cancel` support reservation review, cash-payment confirmation, and hotel cancellation with reason and full refund where eligible.
- `GET /api/v1/admin/bookings/{reference}/payment-events` returns the append-only payment timeline, including checkout creation, verified payment, cancellation/refund requests, cash confirmation, hold expiry, provider refund submission and outcome, and staff cash-refund confirmation. It omits guest contact details and checkout URLs.
- `GET /api/v1/admin/refunds`, `POST /api/v1/admin/refunds/{id}/retry`, and `/adjust` expose refund queue state, retry failed PayMongo refunds, or adjust pending refund amount with a required reason. Pending cash refunds can be marked returned after staff verify the offline refund.
- `GET/PUT /api/v1/admin/policies/cancellation/{id}`, `/reschedule`, and `/operations` manage cancellation tiers, reschedule rules, cash hold duration, passcode release window, hotel-local check-in/check-out times, and the early-checkout refund percentage. Check-in/out defaults are 15:00/11:00 Asia/Manila and should be configured to the hotel's actual hours. Stays are marked `COMPLETED` after configured checkout time. `GET/POST/PUT/DELETE /api/v1/admin/policies/peak-season` manages seasonal cancellation overrides.
- `GET /api/v1/admin/audit` supports audit review.
- `GET /api/v1/admin/reports/cancellations` provides monthly booking-cohort cancellation rates and cancellation reason/refund totals for a date range.
- `POST /api/v1/support/tickets` accepts customer requests with optional booking reference; staff can review and update tickets under `/api/v1/staff/support/tickets`.
- `GET /api/v1/staff/access-codes/pending`, `GET /api/v1/staff/access-codes/{reference}`, and `POST /api/v1/staff/access-codes/{reference}/provisioned` support manual physical-lock setup. Code retrieval is restricted to confirmed, paid bookings within the release window and is audited. Customer delivery remains blocked until staff confirm the code and its validity period have been set on the room lock.
- `GET /api/v1/staff/access-codes/physical-actions`, `GET /api/v1/staff/access-codes/physical-actions/{actionId}`, and `POST /api/v1/staff/access-codes/physical-actions/{actionId}/completed` handle physical lock cleanup after cancellation, rescheduling, early checkout, and scheduled stay completion. The task endpoint exposes the code only to staff while pending; completion records an audit event and erases task ciphertext.
- `GET /api/v1/staff/check-ins/arrivals` lists active paid stays covering the current `Asia/Manila` date. `POST /api/v1/staff/check-ins/{reference}` accepts `{ "documentType": "GOVERNMENT_ID", "identityConfirmed": true }` after staff inspect the original ID and match the guest name. It records the ID category, verifying staff member, and check-in time without storing an ID number or image; the mutation is audited.
- The staff workspace is available at `/admin`. Public support ticket submission is exposed through the support API.
- Notifications and access-code release have an internal outbox/scheduler. Enable `ACCESS_CODE_ENABLED` only after supplying the base64 AES-256 `ROOM_ACCESS_ENCRYPTION_KEY` and configuring the hotel's manual or vendor provisioning process.

The email/SMS outbox covers booking received, confirmed payment and room number, cash payment reminders and expired holds, customer/hotel cancellation, refund updates, date changes, and access-code release. Cash-hold expiry notices are sent only after the server has expired the hold and released the dates. Access codes are never included in the in-app notification feed.

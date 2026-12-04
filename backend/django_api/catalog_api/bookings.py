"""Public booking quote, reservation and status endpoints backed by PostgreSQL."""
"""LLAGAS PART"""
import hashlib
import hmac
import json
import os
import re
import secrets
import base64
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone
from decimal import Decimal, InvalidOperation
from urllib.parse import quote

from django.db import connection, transaction
from django.http import JsonResponse
from django.utils.dateparse import parse_date
from django.utils.timezone import localdate
from django.views.decorators.csrf import csrf_exempt
from django.views.decorators.http import require_GET, require_POST

from .views import ACTIVE_BOOKING_STATUSES, _row, _error

ONLINE_METHODS = {"GCASH": "gcash", "MAYA": "paymaya", "GRABPAY": "grab_pay", "CARD": "card"}
ALL_METHODS = {*ONLINE_METHODS, "CASH"}
PHONE_PATTERN = re.compile(r"^\+?[0-9 ()-]{7,25}$")


def _token_for(key: str) -> str:
    secret = os.environ.get("APP_BOOKING_STATUS_SECRET", "local-development-only-change-before-deploy-please")
    digest = hmac.new(secret.encode(), ("booking-status:" + key).encode(), hashlib.sha256).digest()
    return base64.urlsafe_b64encode(digest).decode().rstrip("=")


def _fingerprint(body: dict) -> str:
    canonical = "\n".join((
        body["roomSlug"], body["checkIn"], body["checkOut"], str(body["guests"]),
        body["guestName"].strip(), body["guestEmail"].strip().lower(), body["guestPhone"].strip(),
        format(Decimal(str(body["expectedTotal"])).quantize(Decimal("0.01")), ".2f"), body["paymentMethod"],
        str(bool(body["privacyAccepted"])).lower(), str(bool(body["termsAccepted"])).lower(),
    ))
    return hashlib.sha256(canonical.encode()).hexdigest()


def _validate(body: dict):
    required = ("roomSlug", "checkIn", "checkOut", "guests", "guestName", "guestEmail", "guestPhone", "expectedTotal", "paymentMethod")
    if not isinstance(body, dict) or any(key not in body for key in required):
        raise ValueError("Complete all required booking details.")
    check_in, check_out = parse_date(str(body["checkIn"])), parse_date(str(body["checkOut"]))
    try:
        guests = int(body["guests"])
        total = Decimal(str(body["expectedTotal"]))
    except (ValueError, TypeError, InvalidOperation):
        raise ValueError("Guest count or quoted total is invalid.")
    name, email, phone = str(body["guestName"]).strip(), str(body["guestEmail"]).strip(), str(body["guestPhone"]).strip()
    method = str(body["paymentMethod"]).upper()
    if check_in is None or check_out is None or check_in < localdate() or check_out <= check_in:
        raise ValueError("Choose a valid future date range.")
    if (check_out - check_in).days > 30:
        raise ValueError("A booking can be at most 30 nights in this release.")
    if not 1 <= guests <= 20 or len(name) < 1 or len(name) > 160 or len(email) > 254 or not re.fullmatch(r"[^@\s]+@[^@\s]+\.[^@\s]+", email) or not PHONE_PATTERN.fullmatch(phone):
        raise ValueError("Guest details are invalid.")
    if not total.is_finite() or total < 0 or total.as_tuple().exponent < -2 or method not in ALL_METHODS:
        raise ValueError("Payment method or quoted total is invalid.")
    if body.get("privacyAccepted") is not True or body.get("termsAccepted") is not True:
        raise ValueError("Accept the privacy notice and booking terms to continue.")
    body.update(checkIn=check_in.isoformat(), checkOut=check_out.isoformat(), guests=guests, expectedTotal=total.quantize(Decimal("0.01")), guestName=name, guestEmail=email.lower(), guestPhone=phone, paymentMethod=method)
    return check_in, check_out


def _booking_quote(room, check_in, check_out, guests):
    nights = (check_out - check_in).days
    nightly = Decimal(room["price_per_night"])
    return {"roomSlug": room["slug"], "roomName": room["name"], "checkIn": check_in.isoformat(), "checkOut": check_out.isoformat(), "guests": guests, "nights": nights, "pricePerNight": float(nightly), "totalAmount": float(nightly * nights), "available": _room_available_for_booking(room["id"], check_in, check_out)}


def _room_available_for_booking(room_id, start, end):
    with connection.cursor() as cursor:
        cursor.execute("""SELECT EXISTS (SELECT 1 FROM room_unit ru WHERE ru.room_id=%s AND ru.active
          AND NOT EXISTS (SELECT 1 FROM blocked_date d WHERE d.room_unit_id=ru.id AND d.start_date < %s AND d.end_date > %s)
          AND NOT EXISTS (SELECT 1 FROM booking b WHERE b.room_unit_id=ru.id AND b.status IN ('PENDING','CONFIRMED','RESCHEDULED') AND b.check_in < %s AND b.check_out > %s)
          AND NOT EXISTS (SELECT 1 FROM reschedule_adjustment a WHERE a.room_unit_id=ru.id AND a.status='PENDING' AND a.proposed_check_in < %s AND a.proposed_check_out > %s))""", [room_id, end, start, end, start, end, start])
        return bool(cursor.fetchone()[0])


@require_GET
def quote_booking(request):
    slug = request.GET.get("roomSlug", "")
    check_in, check_out = parse_date(request.GET.get("checkIn", "")), parse_date(request.GET.get("checkOut", ""))
    try:
        guests = int(request.GET.get("guests", ""))
    except ValueError:
        return _error(400, "INVALID_REQUEST", "Guest count is invalid.")
    if not check_in or not check_out or check_in < localdate() or check_out <= check_in or (check_out - check_in).days > 30:
        return _error(400, "INVALID_REQUEST", "Choose a valid future date range of up to 30 nights.")
    room = _row("SELECT id, slug, name, price_per_night, max_guests FROM room WHERE slug=%s AND active=TRUE", [slug])
    if not room:
        return _error(404, "ROOM_NOT_FOUND", "Room was not found.")
    if guests < 1 or guests > room["max_guests"]:
        return _error(400, "INVALID_REQUEST", "Guest count exceeds this room's capacity.")
    return JsonResponse(_booking_quote(room, check_in, check_out, guests))


def _response_for(row, token):
    nights = (row["check_out"] - row["check_in"]).days
    result = {"reference": row["reference"], "bookingStatus": row["booking_status"], "paymentStatus": row["payment_status"], "paymentMethod": row["payment_method"], "roomName": row["room_name_snapshot"], "checkIn": row["check_in"].isoformat(), "checkOut": row["check_out"].isoformat(), "guests": row["guest_count"], "nights": nights, "pricePerNight": float(row["price_per_night_snapshot"]), "totalAmount": float(row["total_amount"]), "holdExpiresAt": row["hold_expires_at"].astimezone(timezone.utc).isoformat(), "checkoutUrl": row["checkout_url"], "statusAccessToken": token}
    return result


def _fetch_by_key(key):
    return _row("""SELECT b.*, b.status AS booking_status, p.status AS payment_status, p.checkout_url
      FROM booking b JOIN booking_payment p ON p.booking_id=b.id WHERE b.client_request_key=%s""", [key])


def _create_paymongo_checkout(row, token):
    secret = os.environ.get("PAYMONGO_SECRET_KEY", "").strip()
    if not secret:
        raise RuntimeError("PayMongo checkout is not configured. Add a test secret key to backend/.env first.")
    if not (secret.startswith("sk_test_") or secret.startswith("sk_live_")):
        raise RuntimeError("PayMongo secret key is not valid.")
    base = os.environ.get("FRONTEND_BASE_URL", "http://localhost:5173").rstrip("/")
    reference = quote(row["reference"])
    status_token = quote(token)
    success = f"{base}/payment-result?reference={reference}#token={status_token}"
    payload = {"data": {"attributes": {"line_items": [{"name": f"{row['room_name_snapshot']} · {row['check_in']} to {row['check_out']}", "amount": int(Decimal(row["total_amount"]) * 100), "currency": "PHP", "quantity": 1}], "payment_method_types": [ONLINE_METHODS[row["payment_method"]]], "success_url": success, "cancel_url": success.replace("#token=", "&cancelled=true#token="), "reference_number": row["reference"], "send_email_receipt": True, "metadata": {"booking_id": str(row["id"])}}}}
    auth = base64.b64encode((secret + ":").encode()).decode()
    req = urllib.request.Request("https://api.paymongo.com/v2/checkout_sessions", data=json.dumps(payload).encode(), headers={"Authorization": "Basic " + auth, "Content-Type": "application/json", "Idempotency-Key": "checkout-" + str(row["id"])}, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=15) as response:
            data = json.loads(response.read())
        checkout_id = data["data"]["id"]
        checkout_url = data["data"]["attributes"]["checkout_url"]
    except (urllib.error.URLError, KeyError, ValueError, TimeoutError) as exc:
        raise RuntimeError("PayMongo checkout could not be reached. Your room is held temporarily; retry this booking shortly.") from exc
    if not checkout_url.startswith("https://checkout.paymongo.com/"):
        raise RuntimeError("PayMongo provider returned an invalid checkout session.")
    with connection.cursor() as cursor:
        cursor.execute("UPDATE booking_payment SET provider_checkout_session_id=%s, checkout_url=%s, updated_at=now() WHERE booking_id=%s AND status='PENDING'", [checkout_id, checkout_url, row["id"]])
    row["checkout_url"] = checkout_url
    return row


@csrf_exempt
@require_POST
def create_booking(request):
    key = request.headers.get("Idempotency-Key", "")
    if not 8 <= len(key) <= 128:
        return _error(400, "INVALID_REQUEST", "A valid Idempotency-Key header is required.")
    try:
        body = json.loads(request.body)
        check_in, check_out = _validate(body)
        fingerprint = _fingerprint(body)
    except (ValueError, TypeError, json.JSONDecodeError) as exc:
        return _error(400, "INVALID_REQUEST", str(exc) or "Booking request is invalid.")
    if body["paymentMethod"] in ONLINE_METHODS and not os.environ.get("PAYMONGO_SECRET_KEY", "").strip():
        return _error(503, "PAYMENT_NOT_CONFIGURED", "PayMongo checkout is not configured. Add a test secret key to backend/.env first.")
    token = _token_for(key)
    try:
        with transaction.atomic():
            with connection.cursor() as cursor:
                # Serialize requests sharing either an idempotency key or room inventory.
                cursor.execute("SELECT pg_advisory_xact_lock(hashtext(%s))", ["booking-key:" + key])
            prior = _fetch_by_key(key)
            if prior:
                if prior["request_fingerprint"] != fingerprint:
                    return _error(409, "IDEMPOTENCY_KEY_REUSED", "This request key was already used for different booking details.")
                row = prior
            else:
                room = _row("SELECT id, name, price_per_night, max_guests FROM room WHERE slug=%s AND active=TRUE", [body["roomSlug"]])
                if not room:
                    return _error(404, "ROOM_NOT_FOUND", "Room was not found.")
                if body["guests"] > room["max_guests"]:
                    return _error(400, "INVALID_REQUEST", "Guest count exceeds this room's capacity.")
                with connection.cursor() as cursor:
                    cursor.execute("SELECT pg_advisory_xact_lock(hashtext(%s))", ["room-inventory:" + body["roomSlug"]])
                    cursor.execute("SELECT id FROM room_unit WHERE room_id=%s AND active=TRUE ORDER BY room_number FOR UPDATE", [room["id"]])
                    units = [item[0] for item in cursor.fetchall()]
                unit_id = next((unit for unit in units if not _row("""SELECT EXISTS(SELECT 1 FROM blocked_date WHERE room_unit_id=%s AND start_date < %s AND end_date > %s) OR EXISTS(SELECT 1 FROM booking WHERE room_unit_id=%s AND status IN ('PENDING','CONFIRMED','RESCHEDULED') AND check_in < %s AND check_out > %s) OR EXISTS(SELECT 1 FROM reschedule_adjustment WHERE room_unit_id=%s AND status='PENDING' AND proposed_check_in < %s AND proposed_check_out > %s) AS busy""", [unit, check_out, check_in, unit, check_out, check_in, unit, check_out, check_in])["busy"]), None)
                if unit_id is None:
                    return _error(409, "ROOM_UNAVAILABLE", "Those dates are no longer available. Choose another date range.")
                nightly = Decimal(room["price_per_night"]).quantize(Decimal("0.01"))
                total = (nightly * (check_out - check_in).days).quantize(Decimal("0.01"))
                if body["expectedTotal"] != total:
                    return _error(409, "PRICE_CHANGED", "The rate changed. Review the updated quote before booking.")
                reference = "LXS-" + secrets.token_hex(8).upper()
                hold_minutes = int(os.environ.get("APP_BOOKING_HOLD_MINUTES", "120"))
                if body["paymentMethod"] == "CASH":
                    policy = _row("SELECT cash_hold_minutes FROM operational_policy WHERE id=1")
                    hold_minutes = policy["cash_hold_minutes"] if policy else 120
                expires = datetime.now(timezone.utc) + timedelta(minutes=hold_minutes)
                token_hash = hashlib.sha256(token.encode()).hexdigest()
                with connection.cursor() as cursor:
                    cursor.execute("""INSERT INTO booking(reference, room_unit_id, room_name_snapshot, check_in, check_out, guest_count, guest_name, guest_email, guest_phone, price_per_night_snapshot, total_amount, status, payment_method, hold_expires_at, privacy_consent_at, terms_accepted_at, client_request_key, request_fingerprint, status_access_token_hash)
                      VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,'PENDING',%s,%s,now(),now(),%s,%s,%s) RETURNING id""", [reference, unit_id, room["name"], check_in, check_out, body["guests"], body["guestName"], body["guestEmail"], body["guestPhone"], nightly, total, body["paymentMethod"], expires, key, fingerprint, token_hash])
                    booking_id = cursor.fetchone()[0]
                    provider = "PAYMONGO" if body["paymentMethod"] in ONLINE_METHODS else "CASH"
                    cursor.execute("INSERT INTO booking_payment(booking_id, provider, status, amount) VALUES(%s,%s,'PENDING',%s)", [booking_id, provider, total])
                row = _fetch_by_key(key)
        if row["payment_method"] in ONLINE_METHODS and not row["checkout_url"]:
            row = _create_paymongo_checkout(row, token)
        return JsonResponse(_response_for(row, token))
    except RuntimeError as exc:
        return _error(502, "CHECKOUT_FAILED", str(exc))
    except Exception as exc:
        # Integrity constraint races are reported as a normal availability conflict.
        if "booking" in str(exc).lower() or "exclusion" in str(exc).lower():
            return _error(409, "ROOM_UNAVAILABLE", "Those dates were just reserved. Choose another date range.")
        raise


@require_GET
def booking_status(request, reference: str):
    token = request.headers.get("X-Booking-Token", "")
    if len(token) < 40:
        return _error(404, "BOOKING_NOT_FOUND", "Booking could not be found.")
    row = _row("""SELECT b.reference, b.status AS booking_status, p.status AS payment_status, b.payment_method, b.room_name_snapshot, b.check_in, b.check_out, b.guest_count, b.total_amount, b.hold_expires_at
      FROM booking b JOIN booking_payment p ON p.booking_id=b.id WHERE b.reference=%s AND b.status_access_token_hash=%s""", [reference, hashlib.sha256(token.encode()).hexdigest()])
    if not row:
        return _error(404, "BOOKING_NOT_FOUND", "Booking could not be found.")
    return JsonResponse({"reference": row["reference"], "bookingStatus": row["booking_status"], "paymentStatus": row["payment_status"], "paymentMethod": row["payment_method"], "roomName": row["room_name_snapshot"], "checkIn": row["check_in"].isoformat(), "checkOut": row["check_out"].isoformat(), "guests": row["guest_count"], "totalAmount": float(row["total_amount"]), "holdExpiresAt": row["hold_expires_at"].astimezone(timezone.utc).isoformat()})

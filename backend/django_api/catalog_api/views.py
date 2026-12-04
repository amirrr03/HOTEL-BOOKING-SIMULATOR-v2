from datetime import date, timedelta
from decimal import Decimal, InvalidOperation
from uuid import UUID

from django.db import connection
from django.http import JsonResponse
from django.utils.dateparse import parse_date
from django.utils.timezone import localdate
from django.views.decorators.http import require_GET


ACTIVE_BOOKING_STATUSES = ("PENDING", "CONFIRMED", "RESCHEDULED")
MAX_STAY_NIGHTS = 90


def _error(status: int, code: str, message: str) -> JsonResponse:
    return JsonResponse({"code": code, "message": message}, status=status)


def _rows(sql: str, params=()) -> list[dict]:
    with connection.cursor() as cursor:
        cursor.execute(sql, params)
        columns = [column[0] for column in cursor.description]
        return [dict(zip(columns, row)) for row in cursor.fetchall()]


def _row(sql: str, params=()) -> dict | None:
    rows = _rows(sql, params)
    return rows[0] if rows else None


def _parse_range(start_value: str | None, end_value: str | None):
    if (start_value is None) != (end_value is None):
        return None, None, "Both check-in and check-out dates are required."
    if start_value is None:
        return None, None, None
    start, end = parse_date(start_value), parse_date(end_value)
    if start is None or end is None:
        return None, None, "Dates must use YYYY-MM-DD format."
    nights = (end - start).days
    if start < localdate() or nights < 1 or nights > MAX_STAY_NIGHTS:
        return None, None, "Date range must start today or later and cover no more than 90 nights."
    return start, end, None


def _room_availability(room_id: UUID, start: date, end: date) -> bool:
    row = _row(
        """
        SELECT EXISTS (
            SELECT 1
            FROM room_unit ru
            WHERE ru.room_id = %s AND ru.active = TRUE
              AND NOT EXISTS (
                  SELECT 1 FROM blocked_date bd
                  WHERE bd.room_unit_id = ru.id
                    AND bd.start_date < %s AND bd.end_date > %s
              )
              AND NOT EXISTS (
                  SELECT 1 FROM booking b
                  WHERE b.room_unit_id = ru.id
                    AND b.status IN (%s, %s, %s)
                    AND b.check_in < %s AND b.check_out > %s
              )
              AND NOT EXISTS (
                  SELECT 1 FROM reschedule_adjustment ra
                  WHERE ra.room_unit_id = ru.id AND ra.status = 'PENDING'
                    AND ra.proposed_check_in < %s AND ra.proposed_check_out > %s
              )
        ) AS available
        """,
        (
            room_id,
            end,
            start,
            *ACTIVE_BOOKING_STATUSES,
            end,
            start,
            end,
            start,
        ),
    )
    return bool(row["available"])


def _room_payload(room: dict, available: bool | None = None) -> dict:
    room_id = room["id"]
    images = _rows(
        "SELECT image_url, alt_text, sort_order FROM room_image WHERE room_id = %s ORDER BY sort_order, id",
        (room_id,),
    )
    beds = _rows(
        "SELECT bed_type, size, bed_count, illustration_url FROM bed_configuration WHERE room_id = %s ORDER BY id",
        (room_id,),
    )
    amenities = _rows(
        "SELECT name FROM room_amenity WHERE room_id = %s ORDER BY sort_order, name",
        (room_id,),
    )
    payload = {
        "id": str(room_id),
        "slug": room["slug"],
        "name": room["name"],
        "description": room["description"],
        "maxGuests": room["max_guests"],
        "pricePerNight": float(room["price_per_night"]),
        "images": [
            {"url": item["image_url"], "altText": item["alt_text"], "sortOrder": item["sort_order"]}
            for item in images
        ],
        "beds": [
            {
                "bedType": item["bed_type"],
                "size": item["size"],
                "count": item["bed_count"],
                "illustrationUrl": item["illustration_url"],
            }
            for item in beds
        ],
        "amenities": [item["name"] for item in amenities],
    }
    if available is not None:
        payload["available"] = available
    return payload


@require_GET
def hotel(_request):
    item = _row(
        "SELECT id, name, description, address, latitude, longitude, phone, email, timezone FROM hotel ORDER BY created_at, id LIMIT 1"
    )
    if item is None:
        return _error(404, "HOTEL_NOT_CONFIGURED", "Hotel profile is not configured yet.")
    return JsonResponse(
        {
            "id": str(item["id"]),
            "name": item["name"],
            "description": item["description"],
            "address": item["address"],
            "latitude": float(item["latitude"]) if item["latitude"] is not None else None,
            "longitude": float(item["longitude"]) if item["longitude"] is not None else None,
            "phone": item["phone"],
            "email": item["email"],
            "timezone": item["timezone"],
        }
    )


@require_GET
def rooms(request):
    start, end, error = _parse_range(request.GET.get("checkIn"), request.GET.get("checkOut"))
    if error:
        return _error(400, "INVALID_REQUEST", error)
    try:
        guests = int(request.GET["guests"]) if "guests" in request.GET else None
        if guests is not None and not 1 <= guests <= 20:
            raise ValueError
        max_price = Decimal(request.GET["maxPrice"]) if "maxPrice" in request.GET else None
        if max_price is not None and max_price < 0:
            raise ValueError
    except (ValueError, InvalidOperation):
        return _error(400, "INVALID_REQUEST", "Guest count or maximum price is invalid.")

    clauses = ["active = TRUE"]
    params: list = []
    if guests is not None:
        clauses.append("max_guests >= %s")
        params.append(guests)
    if max_price is not None:
        clauses.append("price_per_night <= %s")
        params.append(max_price)
    result = _rows(
        "SELECT id, slug, name, description, max_guests, price_per_night FROM room WHERE "
        + " AND ".join(clauses)
        + " ORDER BY price_per_night, name",
        params,
    )
    payload = []
    for item in result:
        available = _room_availability(item["id"], start, end) if start is not None else None
        if available is not False:
            payload.append(_room_payload(item, available))
    return JsonResponse(payload, safe=False)


@require_GET
def room(_request, slug: str):
    item = _row(
        "SELECT id, slug, name, description, max_guests, price_per_night FROM room WHERE slug = %s AND active = TRUE",
        (slug,),
    )
    if item is None:
        return _error(404, "ROOM_NOT_FOUND", "Room was not found.")
    return JsonResponse(_room_payload(item))


@require_GET
def availability(_request, slug: str):
    item = _row("SELECT id FROM room WHERE slug = %s AND active = TRUE", (slug,))
    if item is None:
        return _error(404, "ROOM_NOT_FOUND", "Room was not found.")
    start, end, error = _parse_range(_request.GET.get("from"), _request.GET.get("to"))
    if error or start is None or end is None:
        return _error(400, "INVALID_REQUEST", error or "Both from and to dates are required.")
    days = []
    current = start
    while current < end:
        days.append({"date": current.isoformat(), "available": _room_availability(item["id"], current, current + timedelta(days=1))})
        current += timedelta(days=1)
    return JsonResponse({"roomSlug": slug, "from": start.isoformat(), "to": end.isoformat(), "days": days})

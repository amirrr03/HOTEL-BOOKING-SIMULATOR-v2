""" Olarte """
"""Django views delegate discovery, prices and reservations to HotelService."""

import secrets
from datetime import date, timedelta
from urllib.parse import urlencode

from django.http import Http404
from django.shortcuts import redirect, render
from django.utils import timezone
from django.views.decorators.http import require_http_methods, require_POST

from .domain import (
    BookingError,
    DuplicateBookingError,
    Guest,
    REGIONS,
    format_php_number,
    hotel,
)

DESTINATIONS = tuple(
    sorted({property_obj.city for property_obj in hotel.all_hotels()}, key=str.casefold)
)
DESTINATION_OPTIONS = tuple(
    {
        "name": name,
        "region": next(
            property_obj.region
            for property_obj in hotel.all_hotels()
            if property_obj.city == name
        ),
    }
    for name in DESTINATIONS
)
PRICE_CATEGORIES = {
    "budget": (500, 1500),
    "affordable": (1501, 3000),
    "mid-range": (3001, 5000),
    "premium": (5001, 10000),
    "luxury": (10001, 20000),
    "ultra-luxury": (20001, None),
}


def _dates(params):
    today = timezone.localdate()
    errors = []
    try:
        check_in = date.fromisoformat(params.get("check_in", ""))
        if check_in < today:
            errors.append("Check-in must be today or a future date.")
            check_in = today + timedelta(days=1)
    except (ValueError, TypeError):
        if params.get("check_in"):
            errors.append("Enter a valid check-in date.")
        check_in = today + timedelta(days=1)
    try:
        check_out = date.fromisoformat(params.get("check_out", ""))
        if check_out <= check_in or (check_out - check_in).days > 30:
            if params.get("check_out"):
                errors.append(
                    "Check-out must be after check-in, with a stay of up to 30 nights."
                )
            check_out = check_in + timedelta(days=3)
    except (ValueError, TypeError):
        if params.get("check_out"):
            errors.append("Enter a valid check-out date.")
        check_out = check_in + timedelta(days=3)
    return check_in, check_out, errors


def _search_context(params):
    check_in, check_out, date_errors = _dates(params)
    room_value = _integer(params.get("room_count"), 1)
    adults_value = _integer(params.get("adults"), 2)
    children_value = _integer(params.get("children"), 0)
    region = params.get("region", "").strip()
    if region and region not in REGIONS:
        date_errors.append(
            "Choose Luzon, Visayas, or Mindanao when filtering by island group."
        )
    if "room_count" in params and not 1 <= room_value <= 3:
        date_errors.append(
            "Choose between 1 and 3 rooms; this simulator models up to 3 rooms per type."
        )
    if "adults" in params and not 1 <= adults_value <= 6:
        date_errors.append("Choose between 1 and 6 adults.")
    if "children" in params and not 0 <= children_value <= 4:
        date_errors.append("Choose between 0 and 4 children.")
    values = {
        "destinations": DESTINATION_OPTIONS,
        "destination": params.get("destination", "").strip(),
        "region": region if region in REGIONS else "",
        "regions": REGIONS,
        "check_in": check_in.isoformat(),
        "check_out": check_out.isoformat(),
        "check_in_display": check_in.strftime("%d %b %Y"),
        "check_out_display": check_out.strftime("%d %b %Y"),
        "check_in_min": timezone.localdate().isoformat(),
        "adults": max(1, min(6, adults_value)),
        "children": max(0, min(4, children_value)),
        "room_count": max(1, min(3, room_value)),
        "check_out_min": (check_in + timedelta(days=1)).isoformat(),
        "check_out_max": (check_in + timedelta(days=30)).isoformat(),
        "date_errors": date_errors,
    }
    values["search_query"] = urlencode(
        {
            key: values[key]
            for key in (
                "destination",
                "region",
                "check_in",
                "check_out",
                "adults",
                "children",
                "room_count",
            )
            if values[key] != ""
        }
    )
    return values


def _integer(value, fallback):
    try:
        return int(value)
    except (ValueError, TypeError):
        return fallback


def _hotel_card(hotel_obj, check_in, check_out, room_count, adults=2, children=0):
    suitable = [
        room
        for room in hotel_obj.rooms
        if room.capacity * room_count >= adults + children
    ]
    available_rooms = [
        room
        for room in suitable
        if hotel.available(room, check_in, check_out, room_count)
    ]
    room_quotes = [
        (room, room.quote(check_in, (check_out - check_in).days, room_count))
        for room in available_rooms
    ]
    lowest_room, lowest_total = (
        min(room_quotes, key=lambda item: item[1]) if room_quotes else (None, 0)
    )
    return {
        "hotel": hotel_obj,
        "lowest_room": lowest_room,
        "estimated_total": lowest_total,
        "estimated_total_display": f"₱{format_php_number(lowest_total)}",
        "available_room_count": len(available_rooms),
    }


def home(request):
    context = _search_context(request.GET)
    all_properties = hotel.all_hotels()
    context["destination_groups"] = [
        {
            "region": region,
            "count": sum(
                property_obj.region == region for property_obj in all_properties
            ),
            "image": next(
                (
                    property_obj.image
                    for property_obj in all_properties
                    if property_obj.region == region
                ),
                "",
            ),
        }
        for region in REGIONS
    ]
    context["region_hotels"] = [
        {
            "region": region,
            "hotels": [property_obj for property_obj in all_properties if property_obj.region == region],
        }
        for region in REGIONS
    ]
    return render(request, "booking/home.html", context)


def room_list(request):
    context = _search_context(request.GET)
    category = request.GET.get("price_category", "")
    if category in PRICE_CATEGORIES:
        minimum, maximum = PRICE_CATEGORIES[category]
    else:
        minimum = max(0, min(50000, _integer(request.GET.get("min_price"), 0)))
        requested_maximum = max(
            0, min(50000, _integer(request.GET.get("max_price"), 50000))
        )
        filter_errors = (
            ["Maximum nightly price must be at least the minimum price."]
            if requested_maximum < minimum
            else []
        )
        maximum = max(minimum, requested_maximum)
    if category in PRICE_CATEGORIES:
        filter_errors = []
    sort = request.GET.get("sort", "recommended")
    if sort not in {"recommended", "price_asc", "price_desc"}:
        sort = "recommended"
    matched = hotel.find_hotels(
        context["destination"], minimum, maximum, sort, context["region"]
    )
    check_in, check_out = date.fromisoformat(context["check_in"]), date.fromisoformat(
        context["check_out"]
    )
    properties = (
        []
        if context["date_errors"] or filter_errors
        else [
            _hotel_card(
                item,
                check_in,
                check_out,
                context["room_count"],
                context["adults"],
                context["children"],
            )
            for item in matched
        ]
    )
    properties = [item for item in properties if item["available_room_count"]]
    context.update(
        {
            "properties": properties,
            "match_count": len(properties),
            "minimum": minimum,
            "maximum": maximum,
            "sort": sort,
            "price_category": category,
            "region_counts": {
                region: sum(
                    property_obj.region == region for property_obj in hotel.all_hotels()
                )
                for region in REGIONS
            },
            "region_links": [
                {
                    "name": region,
                    "count": sum(
                        property_obj.region == region
                        for property_obj in hotel.all_hotels()
                    ),
                    "query": urlencode(
                        {
                            key: context[key]
                            for key in (
                                "destination",
                                "check_in",
                                "check_out",
                                "adults",
                                "children",
                                "room_count",
                            )
                            if context[key] != ""
                        }
                        | {"region": region}
                    ),
                }
                for region in REGIONS
            ],
            "slider_maximum": maximum if maximum is not None else 50000,
            "slider_maximum_display": f"{maximum if maximum is not None else 50000:,}",
            "price_categories": PRICE_CATEGORIES,
            "filter_errors": filter_errors,
        }
    )
    return render(request, "booking/rooms.html", context)


def hotel_detail(request, hotel_id):
    try:
        property_obj = hotel.get_hotel(hotel_id)
    except KeyError as exc:
        raise Http404(str(exc))
    context = _search_context(request.GET)
    check_in, check_out = date.fromisoformat(context["check_in"]), date.fromisoformat(
        context["check_out"]
    )
    room_options = []
    for room in property_obj.rooms:
        available = (
            not context["date_errors"]
            and room.capacity * context["room_count"]
            >= context["adults"] + context["children"]
            and hotel.available(room, check_in, check_out, context["room_count"])
        )
        amount = room.quote(
            check_in, (check_out - check_in).days, context["room_count"]
        )
        room_options.append(
            {
                "room": room,
                "available": available,
                "estimated_total": amount,
                "estimated_total_display": f"₱{format_php_number(amount)}",
            }
        )
    context.update(
        {
            "property": property_obj,
            "room_options": room_options,
            "nights": (check_out - check_in).days,
            "nearby_places": property_obj.get_nearby_places(),
            "nearby_categories": tuple(dict.fromkeys(place["category"] for place in property_obj.get_nearby_places())),
            "nearest_airport": property_obj.nearest_place("Airport"),
            "nearest_beach": property_obj.nearest_place("Beach"),
            "map_preview": property_obj.map_preview,
            "location_map_data": {
                "hotel": {"name": property_obj.name, "latitude": property_obj.latitude, "longitude": property_obj.longitude},
                "places": property_obj.get_nearby_places(),
            },
        }
    )
    return render(request, "booking/hotel_detail.html", context)


def legacy_room_detail(request, room_id):
    """Show the room's gallery and specification panel."""
    try:
        room = hotel.get_room(room_id)
    except KeyError as exc:
        raise Http404(str(exc))
    property_obj = hotel.hotel_for_room(room)
    return render(
        request,
        "booking/room_detail.html",
        {"room": room, "property": property_obj, "gallery_images": room.get_gallery()},
    )


@require_http_methods(["GET", "POST"])
def booking_form(request, room_id):
    try:
        room = hotel.get_room(room_id)
    except KeyError as exc:
        raise Http404(str(exc))
    property_obj = hotel.hotel_for_room(room)
    context = _search_context(request.GET if request.method == "GET" else request.POST)
    errors, estimate = list(context["date_errors"]), None
    adults, children, room_count = (
        context["adults"],
        context["children"],
        context["room_count"],
    )
    form_tokens = request.session.get("booking_form_tokens", [])
    completed_tokens = request.session.get("completed_booking_tokens", {})
    if request.method == "GET":
        submission_token = secrets.token_urlsafe(18)
        form_tokens.append(submission_token)
        request.session["booking_form_tokens"] = form_tokens[-5:]
    else:
        submission_token = request.POST.get("submission_token", "")
        token_valid = submission_token in form_tokens
        if not token_valid and submission_token in completed_tokens:
            existing = next(
                (
                    item
                    for item in request.session.get("bookings", [])
                    if item["reference"] == completed_tokens[submission_token]
                ),
                None,
            )
            if existing:
                request.session["booking"] = existing
                return redirect("confirmation")
        if not token_valid:
            errors.append(
                "This reservation form has already been submitted or expired. Review your booking and try again."
            )
            submission_token = secrets.token_urlsafe(18)
            form_tokens.append(submission_token)
            request.session["booking_form_tokens"] = form_tokens[-5:]
    check_in, check_out = date.fromisoformat(context["check_in"]), date.fromisoformat(
        context["check_out"]
    )

    if request.method == "POST" and token_valid:
        try:
            adults = int(request.POST.get("adults", "2"))
            children = int(request.POST.get("children", "0"))
            room_count = int(request.POST.get("room_count", "1"))
            check_in = date.fromisoformat(request.POST.get("check_in", ""))
            check_out = date.fromisoformat(request.POST.get("check_out", ""))
            context.update(
                {
                    "adults": adults,
                    "children": children,
                    "room_count": room_count,
                    "check_in": check_in.isoformat(),
                    "check_out": check_out.isoformat(),
                }
            )
            # This simulator deliberately collects no guest identity or contact details.
            guest = Guest("Simulator guest", "not-collected@example.invalid")
            estimate = hotel.estimate(room, check_in, check_out, room_count)
            if (
                adults < 1
                or children < 0
                or adults + children > room.capacity * room_count
            ):
                errors.append(
                    f"This selection accommodates up to {room.capacity * room_count} guests."
                )
            if not hotel.available(room, check_in, check_out, room_count):
                errors.append(
                    "This room type is unavailable for those dates. Please choose another room or stay."
                )
            if not errors:
                booking = hotel.create_booking(
                    room,
                    guest,
                    check_in,
                    check_out,
                    adults,
                    children,
                    room_count,
                    secrets.token_hex(4).upper(),
                    idempotency_key=submission_token,
                )
                saved = _booking_dict(booking, property_obj, room)
                saved["search_query"] = context["search_query"]
                bookings = request.session.get("bookings", [])
                bookings.insert(0, saved)
                request.session["bookings"] = bookings[:3]
                request.session["booking"] = saved
                request.session["booking_form_tokens"] = [
                    token
                    for token in request.session.get("booking_form_tokens", [])
                    if token != submission_token
                ]
                completed_tokens[submission_token] = saved["reference"]
                request.session["completed_booking_tokens"] = dict(
                    list(completed_tokens.items())[-5:]
                )
                request.session.set_expiry(7 * 24 * 60 * 60)
                return redirect("confirmation")
        except ValueError:
            errors.append(
                "Enter valid dates and guest counts. Check-out must be after check-in."
            )
        except DuplicateBookingError as exc:
            errors.append(str(exc))
        except BookingError as exc:
            errors.append(str(exc))

    if estimate is None:
        try:
            estimate = hotel.estimate(room, check_in, check_out, room_count)
        except BookingError:
            estimate = room.base_rate
    context.update(
        {
            "room": room,
            "property": property_obj,
            "gallery_images": room.get_gallery(),
            "submission_token": submission_token,
            "errors": errors,
            "estimate": estimate,
            "available": not errors
            and hotel.available(room, check_in, check_out, room_count),
            "nights": max(1, (check_out - check_in).days),
            "nightly_rates": [
                {
                    "date": (check_in + timedelta(days=offset)).strftime("%d %b %Y"),
                    "rate": room.calculate_rate(check_in + timedelta(days=offset)),
                    "rate_display": format_php_number(room.calculate_rate(check_in + timedelta(days=offset))),
                    "weekend": room.calculate_rate(check_in + timedelta(days=offset))
                    > room.base_rate,
                }
                for offset in range(max(1, min(30, (check_out - check_in).days)))
            ],
            "estimate_display": f"₱{format_php_number(estimate)}",
            "estimate_per_night": estimate
            // max(1, room_count * max(1, (check_out - check_in).days)),
        }
    )
    return render(request, "booking/booking_form.html", context)


def _booking_dict(booking, property_obj, room):
    return {
        "reference": booking.reference,
        "hotel_id": property_obj.id,
        "hotel_name": property_obj.name,
        "location": property_obj.location,
        "destination": property_obj.destination,
        "room_id": room.id,
        "room_name": room.name,
        "category": room.category,
        "image": room.main_image["path"],
        "images": list(room.get_gallery()),
        "check_in": booking.check_in.isoformat(),
        "check_in_display": booking.check_in.strftime("%d %b %Y"),
        "check_out": booking.check_out.isoformat(),
        "check_out_display": booking.check_out.strftime("%d %b %Y"),
        "nights": booking.nights,
        "adults": booking.adults,
        "children": booking.children,
        "room_count": booking.room_count,
        # Django's signed-cookie session uses JSON; keep exact Decimal values
        # as decimal strings rather than coercing money to float.
        "nightly_rate": str(room.base_rate),
        "nightly_rate_display": f"₱{format_php_number(room.base_rate)}",
        "subtotal": str(booking.subtotal),
        "subtotal_display": f"₱{format_php_number(booking.subtotal)}",
        "additional_charges": str(booking.additional_charges),
        "additional_charges_display": f"₱{format_php_number(booking.additional_charges)}",
        "total": str(booking.total),
        "total_display": f"₱{format_php_number(booking.total)}",
    }


def confirmation(request):
    booking = request.session.get("booking")
    if not booking:
        return redirect("my_bookings")
    if "hotel_name" not in booking:
        # Upgrade session summaries created by the original four-room simulator.
        try:
            room = hotel.get_room(booking.get("room_id", ""))
            property_obj = hotel.hotel_for_room(room)
            check_in = date.fromisoformat(booking["check_in"])
            nights = max(1, int(booking.get("nights", 1)))
            total = int(booking.get("total", room.base_rate * nights))
            upgraded = {
                "reference": booking.get("reference", secrets.token_hex(3).upper()),
                "hotel_id": property_obj.id,
                "hotel_name": property_obj.name,
                "location": property_obj.location,
                "destination": property_obj.destination,
                "room_id": room.id,
                "room_name": booking.get("room_name", room.name),
                "category": room.category,
                "image": room.main_image["path"],
                "images": list(room.get_gallery()),
                "room_main_image": room.main_image["path"],
                "check_in": check_in.isoformat(),
                "check_in_display": check_in.strftime("%d %b %Y"),
                "check_out": (check_in + timedelta(days=nights)).isoformat(),
                "check_out_display": (check_in + timedelta(days=nights)).strftime(
                    "%d %b %Y"
                ),
                "nights": nights,
                "adults": int(booking.get("guests", 1)),
                "children": 0,
                "room_count": 1,
                "nightly_rate": str(total // nights),
                "nightly_rate_display": f"₱{format_php_number(total // nights)}",
                "subtotal": str(total),
                "subtotal_display": f"₱{format_php_number(total)}",
                "additional_charges": "0.00",
                "additional_charges_display": "₱0",
                "total": str(total),
                "total_display": f"₱{format_php_number(total)}",
            }
            request.session["booking"] = upgraded
            prior_bookings = request.session.get("bookings", [])
            for item in prior_bookings:
                for field in ("guest_name", "guest_email", "guest_country"):
                    item.pop(field, None)
            request.session["bookings"] = ([upgraded] + prior_bookings)[:3]
            booking = upgraded
        except (KeyError, TypeError, ValueError, BookingError):
            request.session.pop("booking", None)
            return redirect("my_bookings")
    try:
        for field in ("guest_name", "guest_email", "guest_country"):
            booking.pop(field, None)
        confirmed_room = hotel.get_room(booking["room_id"])
        confirmed_property = hotel.hotel_for_room(confirmed_room)
        start = date.fromisoformat(booking["check_in"])
        booking["nightly_breakdown"] = [
            {
                "date": (start + timedelta(days=offset)).strftime("%d %b %Y"),
                "rate": str(confirmed_room.calculate_rate(start + timedelta(days=offset))),
                "rooms_total": str(confirmed_room.calculate_rate(
                    start + timedelta(days=offset)
                )
                * int(booking.get("room_count", 1))),
                "rate_display": f"₱{format_php_number(confirmed_room.calculate_rate(start + timedelta(days=offset)))}",
                "rooms_total_display": f"₱{format_php_number(confirmed_room.calculate_rate(start + timedelta(days=offset)) * int(booking.get('room_count', 1)))}",
                "weekend_adjustment": confirmed_room.calculate_rate(
                    start + timedelta(days=offset)
                )
                > confirmed_room.base_rate,
            }
            for offset in range(int(booking.get("nights", 1)))
        ]
        request.session["booking"] = booking
        request.session.set_expiry(7 * 24 * 60 * 60)
    except (KeyError, TypeError, ValueError):
        booking["nightly_breakdown"] = []
    return render(
        request,
        "booking/confirmation.html",
        {
            "booking": booking,
            "room": confirmed_room,
            "property": confirmed_property,
            "gallery_images": confirmed_room.get_gallery(),
        },
    )


def my_bookings(request):
    bookings = request.session.get("bookings", [])
    for item in bookings:
        for field in ("guest_name", "guest_email", "guest_country"):
            item.pop(field, None)
    request.session["bookings"] = bookings
    request.session.set_expiry(7 * 24 * 60 * 60)
    return render(request, "booking/my_bookings.html", {"bookings": bookings})


@require_POST
def cancel_booking(request, reference):
    bookings = request.session.get("bookings", [])
    removed = next((item for item in bookings if item["reference"] == reference), None)
    if removed:
        hotel.release_booking(reference)
        request.session["bookings"] = [
            item for item in bookings if item["reference"] != reference
        ]
        if request.session.get("booking", {}).get("reference") == reference:
            request.session.pop("booking", None)
    return redirect("my_bookings")

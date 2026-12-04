"""Add a complete bookable room directly to the shared database, without admin login."""

import re
from decimal import Decimal, InvalidOperation

from django.core.management.base import BaseCommand, CommandError
from django.db import connection, transaction


BED_TYPES = ("SINGLE", "DOUBLE", "QUEEN", "KING", "BUNK", "SOFA_BED", "OTHER")
BED_SIZES = ("SINGLE", "DOUBLE", "QUEEN", "KING", "OTHER")


class Command(BaseCommand):
    help = "Insert a room, photo, illustrated bed configuration, amenities, and room unit."

    def add_arguments(self, parser):
        parser.add_argument("--slug", required=True, help="Unique URL slug, for example deluxe-queen")
        parser.add_argument("--name", required=True, help="Room display name")
        parser.add_argument("--description", required=True, help="Room description")
        parser.add_argument("--max-guests", required=True, type=int)
        parser.add_argument("--price", required=True, help="Nightly price in PHP, e.g. 2500.00")
        parser.add_argument("--image-url", required=True, help="HTTPS photo URL or same-site path")
        parser.add_argument("--image-alt", required=True, help="Accessible description for the photo")
        parser.add_argument("--bed-type", required=True, choices=BED_TYPES)
        parser.add_argument("--bed-size", required=True, choices=BED_SIZES)
        parser.add_argument("--bed-count", required=True, type=int)
        parser.add_argument("--bed-illustration-url", required=True, help="HTTPS illustration URL or same-site path")
        parser.add_argument("--room-number", required=True, help="Physical unit number, e.g. 201")
        parser.add_argument("--amenities", default="", help="Comma-separated amenities, e.g. Air conditioning,Private bathroom")

    def handle(self, *args, **options):
        slug = options["slug"].strip().lower()
        name = options["name"].strip()
        description = options["description"].strip()
        image_url = options["image_url"].strip()
        image_alt = options["image_alt"].strip()
        illustration_url = options["bed_illustration_url"].strip()
        room_number = options["room_number"].strip()
        amenities = list(dict.fromkeys(item.strip() for item in options["amenities"].split(",") if item.strip()))
        try:
            price = Decimal(options["price"]).quantize(Decimal("0.01"))
        except (InvalidOperation, ValueError):
            raise CommandError("Price must be a valid amount with up to two decimal places.")

        if not re.fullmatch(r"[a-z0-9]+(?:-[a-z0-9]+)*", slug) or len(slug) > 100:
            raise CommandError("Slug must use lowercase letters, numbers, and single hyphens.")
        if not name or len(name) > 160 or not description or not 1 <= options["max_guests"] <= 20:
            raise CommandError("Enter a room name, description, and capacity from 1 to 20 guests.")
        if price < 0 or len(price.as_tuple().digits) > 12:
            raise CommandError("Price must be a non-negative PHP amount with at most 10 whole digits.")
        if not room_number or len(room_number) > 30 or not image_alt or len(image_alt) > 240:
            raise CommandError("Room number and accessible photo description are required.")
        for label, url in (("Photo", image_url), ("Bed illustration", illustration_url)):
            if not (url.startswith("https://") or (url.startswith("/") and not url.startswith("//"))):
                raise CommandError(f"{label} URL must use HTTPS or a same-site path beginning with one slash.")
        if options["bed_count"] < 1 or options["bed_count"] > 20:
            raise CommandError("Bed count must be between 1 and 20.")
        if any(len(item) > 100 for item in amenities):
            raise CommandError("Each amenity must be 100 characters or fewer.")

        try:
            with transaction.atomic():
                with connection.cursor() as cursor:
                    cursor.execute(
                        "INSERT INTO room(slug,name,description,max_guests,price_per_night,active) VALUES(%s,%s,%s,%s,%s,TRUE) RETURNING id",
                        [slug, name, description, options["max_guests"], price],
                    )
                    room_id = cursor.fetchone()[0]
                    cursor.execute(
                        "INSERT INTO room_image(room_id,image_url,alt_text,sort_order) VALUES(%s,%s,%s,0)",
                        [room_id, image_url, image_alt],
                    )
                    cursor.execute(
                        "INSERT INTO bed_configuration(room_id,bed_type,size,bed_count,illustration_url) VALUES(%s,%s,%s,%s,%s)",
                        [room_id, options["bed_type"], options["bed_size"], options["bed_count"], illustration_url],
                    )
                    for order, amenity in enumerate(amenities):
                        cursor.execute(
                            "INSERT INTO room_amenity(room_id,name,sort_order) VALUES(%s,%s,%s)",
                            [room_id, amenity, order],
                        )
                    cursor.execute(
                        "INSERT INTO room_unit(room_id,room_number,active) VALUES(%s,%s,TRUE)",
                        [room_id, room_number],
                    )
        except Exception as exc:
            if "duplicate key" in str(exc).lower() or "unique constraint" in str(exc).lower():
                raise CommandError("That room slug or room number already exists. Choose a unique value.") from exc
            raise

        self.stdout.write(self.style.SUCCESS(f"Added active room '{name}' ({slug}) with unit {room_number}."))
        self.stdout.write(f"Room ID: {room_id}")

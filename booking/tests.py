from datetime import date
import re

from django.test import SimpleTestCase
from .domain import Guest, InvalidBookingError, InvalidLocationError, Hotel, NearbyPlace, hotel
from .views import _dates, _hotel_card, _search_context


class PricingTests(SimpleTestCase):
    def test_deluxe_weekend_adjustment_is_in_quote(self):
        room = hotel.get_room("cebu-grand-deluxe")
        # 2030-01-04 is Friday and 2030-01-05 is Saturday.
        self.assertEqual(room.calculate_rate(date(2030, 1, 4)), 2860)
        self.assertEqual(room.quote(date(2030, 1, 4), 2), 5720)

    def test_standard_rate_does_not_change_on_weekend(self):
        room = hotel.get_room("cebu-grand-standard")
        self.assertEqual(room.quote(date(2030, 1, 4), 2), room.base_rate * 2)

    def test_estimate_rejects_stays_over_thirty_nights(self):
        room = hotel.get_room("cebu-grand-standard")
        with self.assertRaises(InvalidBookingError):
            hotel.estimate(room, date(2030, 1, 1), date(2030, 2, 1))

    def test_search_estimate_uses_the_lowest_room_that_is_still_available(self):
        room = hotel.get_room("cebu-grand-standard")
        stay_start, stay_end = date(2030, 1, 4), date(2030, 1, 6)
        booking = hotel.create_booking(
            room,
            Guest("Simulator guest", "not-collected@example.invalid"),
            stay_start,
            stay_end,
            adults=2,
            children=0,
            room_count=room.inventory,
            reference="TEST-HOLD",
        )
        try:
            card = _hotel_card(
                hotel.get_hotel("cebu-grand"), stay_start, stay_end, 1, adults=2
            )
            self.assertEqual(card["lowest_room"].id, "cebu-grand-deluxe")
            self.assertEqual(card["estimated_total"], 5720)
        finally:
            hotel.release_booking(booking.reference)


class SearchValidationTests(SimpleTestCase):
    def test_invalid_dates_are_reported_instead_of_silently_accepted(self):
        _, _, errors = _dates({"check_in": "not-a-date", "check_out": "also-invalid"})
        self.assertTrue(any("valid check-in" in error for error in errors))
        self.assertTrue(any("valid check-out" in error for error in errors))

    def test_room_count_above_simulator_inventory_is_reported(self):
        context = _search_context({"room_count": "4"})
        self.assertTrue(
            any("between 1 and 3 rooms" in error for error in context["date_errors"])
        )

    def test_search_parameters_are_carried_forward(self):
        context = _search_context(
            {
                "destination": "Cebu City",
                "adults": "2",
                "children": "1",
                "room_count": "2",
            }
        )
        self.assertIn("destination=Cebu+City", context["search_query"])
        self.assertIn("room_count=2", context["search_query"])


class BookingFlowTests(SimpleTestCase):
    def test_simulated_booking_needs_no_guest_identity_and_confirms_estimate(self):
        from django.test import Client

        client = Client()
        url = "/book/cebu-grand-deluxe/?check_in=2030-01-04&check_out=2030-01-06&adults=2&children=0&room_count=1"
        form = client.get(url)
        self.assertEqual(form.status_code, 200)
        self.assertNotContains(form, 'name="email"')
        self.assertNotContains(form, 'name="name"')
        response = client.post(
            url,
            {
                "submission_token": form.context["submission_token"],
                "check_in": "2030-01-04",
                "check_out": "2030-01-06",
                "adults": "2",
                "children": "0",
                "room_count": "1",
            },
        )
        self.assertRedirects(response, "/confirmation/")
        confirmation = client.get("/confirmation/")
        self.assertContains(confirmation, "NO REAL ROOM RESERVED")
        self.assertContains(confirmation, "5,720")
        hotel.release_booking(confirmation.context["booking"]["reference"])

    def test_replaying_a_reservation_form_does_not_create_a_second_estimate(self):
        from django.test import Client

        client = Client()
        url = "/book/cebu-grand-standard/?check_in=2030-02-04&check_out=2030-02-06&adults=2&children=0&room_count=1"
        form = client.get(url)
        payload = {
            "submission_token": form.context["submission_token"],
            "check_in": "2030-02-04",
            "check_out": "2030-02-06",
            "adults": "2",
            "children": "0",
            "room_count": "1",
        }
        first = client.post(url, payload)
        second = client.post(url, payload)
        self.assertRedirects(first, "/confirmation/")
        self.assertRedirects(second, "/confirmation/")
        history = client.get("/my-bookings/")
        self.assertEqual(len(history.context["bookings"]), 1)

    def test_simulated_reservation_can_be_removed_from_booking_history(self):
        from django.test import Client

        client = Client()
        url = "/book/cebu-grand-standard/?check_in=2030-03-04&check_out=2030-03-06&adults=2&children=0&room_count=1"
        form = client.get(url)
        client.post(
            url,
            {
                "submission_token": form.context["submission_token"],
                "check_in": "2030-03-04",
                "check_out": "2030-03-06",
                "adults": "2",
                "children": "0",
                "room_count": "1",
            },
        )
        booking = client.get("/confirmation/").context["booking"]
        removed = client.post(f"/my-bookings/{booking['reference']}/cancel/")
        self.assertRedirects(removed, "/my-bookings/")
        history = client.get("/my-bookings/")
        self.assertEqual(history.context["bookings"], [])

    def test_guest_selection_is_preserved_by_the_search_form(self):
        from django.test import Client

        response = Client().get("/?adults=3&children=1&room_count=2")
        self.assertEqual(response.status_code, 200)
        self.assertRegex(response.content.decode(), r'value="3"\s+selected')


class CatalogAndEncodingTests(SimpleTestCase):
    def test_haversine_distance_uses_great_circle_kilometres(self):
        self.assertAlmostEqual(Hotel.calculate_distance(0, 0, 0, 1), 111.195, places=2)
        self.assertEqual(Hotel.calculate_distance(10, 123, 10, 123), 0)

    def test_each_hotel_has_a_unique_philippine_pin_and_six_sorted_landmarks(self):
        properties = hotel.all_hotels()
        pins = {(item.latitude, item.longitude) for item in properties}
        self.assertEqual(len(pins), len(properties))
        for property_obj in properties:
            self.assertTrue(4.5 <= property_obj.latitude <= 21.5)
            self.assertTrue(116 <= property_obj.longitude <= 127)
            self.assertIn(property_obj.city, property_obj.address)
            self.assertIn(property_obj.province, property_obj.address)
            places = property_obj.get_nearby_places()
            self.assertGreaterEqual(len(places), 6)
            distances = [place["distance_km"] for place in places]
            self.assertEqual(distances, sorted(distances))
            self.assertTrue(all(place["distance_display"].endswith(" km") for place in places))
            self.assertTrue(all(place["travel_time"] for place in places))

    def test_invalid_map_coordinates_are_rejected(self):
        with self.assertRaises(InvalidLocationError):
            NearbyPlace("Outside", "Beach", 91, 123)
        with self.assertRaises(InvalidLocationError):
            NearbyPlace("Outside", "Beach", 10, 181)

    def test_hotel_detail_cards_and_confirmation_render_location_maps(self):
        from django.test import Client

        client = Client()
        detail = client.get("/hotels/cebu-grand/")
        self.assertEqual(detail.status_code, 200)
        self.assertContains(detail, 'id="hotel-map"')
        self.assertContains(detail, "Get directions")
        self.assertContains(detail, "Nearest airport")
        self.assertContains(detail, "Mactan-Cebu International Airport")
        self.assertContains(detail, "openstreetmap.org/copyright")
        self.assertContains(detail, "leaflet@1.9.4")
        self.assertContains(client.get("/"), "map-preview")

    def test_every_room_has_a_labeled_local_gallery_and_category_amenities(self):
        from pathlib import Path
        from django.conf import settings

        standard = hotel.get_room("cebu-grand-standard")
        deluxe = hotel.get_room("cebu-grand-deluxe")
        expected = {"Bedroom", "Bathroom", "Living Area", "View/Balcony", "Amenities"}
        hotel_paths = []
        for property_obj in hotel.all_hotels():
            self.assertEqual(property_obj.destination, property_obj.city)
            hotel_gallery = property_obj.get_gallery()
            self.assertGreaterEqual(len(hotel_gallery), 5)
            self.assertTrue(all(property_obj.id in photo["path"] for photo in hotel_gallery))
            hotel_paths.append({photo["path"] for photo in hotel_gallery})
            for room in property_obj.rooms:
                self.assertEqual(room.destination, property_obj.destination)
                gallery = room.get_gallery()
                self.assertGreaterEqual(len(gallery), 5)
                self.assertEqual({photo["label"] for photo in gallery}, expected)
                self.assertTrue(all(photo["alt"] for photo in gallery))
                for photo in gallery:
                    self.assertTrue(photo["path"].startswith("/static/"))
                    self.assertIn(property_obj.id, photo["path"])
                    self.assertIn(f"/{room.id.rsplit('-', 1)[-1]}/", photo["path"])
                    self.assertTrue((Path(settings.BASE_DIR) / photo["path"].lstrip("/")).is_file())
            standard_room = property_obj.rooms[0]
            deluxe_room = property_obj.rooms[1]
            self.assertFalse(
                {photo["path"] for photo in standard_room.get_gallery()}
                & {photo["path"] for photo in deluxe_room.get_gallery()}
            )
        for index, paths in enumerate(hotel_paths):
            for other_paths in hotel_paths[index + 1 :]:
                self.assertFalse(paths & other_paths)
        self.assertNotEqual(standard.images, deluxe.images)
        self.assertNotEqual(standard.amenities, deluxe.amenities)

    def test_room_detail_booking_and_confirmation_show_the_room_gallery(self):
        from django.test import Client

        client = Client()
        detail = client.get("/rooms/cebu-grand-deluxe/")
        self.assertEqual(detail.status_code, 200)
        self.assertContains(detail, "data-room-gallery")
        self.assertContains(detail, "Bed")
        self.assertContains(detail, "Maximum guests")
        self.assertContains(detail, "View all photos")
        booking_url = "/book/cebu-grand-deluxe/?check_in=2030-01-04&check_out=2030-01-06&adults=2&children=0&room_count=1"
        form = client.get(booking_url)
        self.assertContains(form, "data-room-gallery")
        client.post(booking_url, {
            "submission_token": form.context["submission_token"],
            "check_in": "2030-01-04", "check_out": "2030-01-06",
            "adults": "2", "children": "0", "room_count": "1",
        })
        confirmation = client.get("/confirmation/")
        self.assertContains(confirmation, "data-room-gallery")
        self.assertContains(confirmation, "/static/images/hotels/cebu-grand/deluxe/bedroom.jpg")
        self.assertContains(confirmation, "map-preview")
        hotel.release_booking(confirmation.context["booking"]["reference"])

    def test_room_prices_stay_in_formatted_pesos_without_decimal_noise(self):
        from django.test import Client

        response = Client().get("/hotels/cebu-grand/")
        self.assertContains(response, "HOTEL OVERVIEW")
        self.assertContains(response, "id=\"hotel-overview\"")
        self.assertContains(response, "₱1,250–₱4,800")
        self.assertContains(response, "₱1,250 / night")
        self.assertNotContains(response, "₱1,250.00")

    def test_sample_catalog_covers_all_island_groups_without_duplicate_cities(self):
        from .domain import REGIONS

        properties = hotel.all_hotels()
        self.assertGreaterEqual(len(properties), 19)
        self.assertEqual(len({item.city for item in properties}), len(properties))
        self.assertEqual({item.region for item in properties}, set(REGIONS))
        for city in (
            "Puerto Princesa",
            "Boracay",
            "Cebu City",
            "Panglao",
            "Siargao",
            "Baguio City",
            "Davao City",
        ):
            self.assertTrue(
                any(
                    item.city == city or city == "Boracay" and item.city == "Boracay"
                    for item in properties
                ),
                city,
            )

    def test_region_filter_is_preserved_in_search_query(self):
        context = _search_context(
            {"destination": "Cebu", "region": "Visayas", "adults": "2"}
        )
        self.assertIn("region=Visayas", context["search_query"])
        self.assertIn("destination=Cebu", context["search_query"])

    def test_rendered_pages_keep_utf8_punctuation_and_peso(self):
        from django.test import Client

        client = Client()
        for path in ("/", "/rooms/"):
            response = client.get(path)
            self.assertEqual(response.status_code, 200)
            body = response.content.decode("utf-8")
            self.assertIn(chr(0x20B1), body)
            self.assertIn(chr(0x2014), body)
            self.assertNotIn(chr(0x00C3) + chr(0x00A2), body)
            self.assertNotIn(
                chr(0x00C3) + chr(0x00A2) + chr(0x00E2) + chr(0x20AC) + chr(0x00AC),
                body,
            )
            self.assertNotIn(chr(0xFFFD), body)

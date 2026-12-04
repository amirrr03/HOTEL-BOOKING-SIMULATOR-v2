"""Database-free hotel inventory and booking rules for the simulator."""
#AMIR OCARIZA PART#

from dataclasses import dataclass
from datetime import date, timedelta
from decimal import Decimal, ROUND_HALF_UP
from math import asinh, atan2, ceil, cos, radians, sin, sqrt, tan, pi
from threading import RLock
from django.utils import timezone
from .location_data import HOTEL_LOCATION_DATA, nearby_specs

REGION_BY_PROVINCE = {
    "Metro Manila": "Luzon",
    "Benguet": "Luzon",
    "Cavite": "Luzon",
    "Palawan": "Luzon",
    "Ilocos Sur": "Luzon",
    "Ifugao": "Luzon",
    "La Union": "Luzon",
    "Cebu": "Visayas",
    "Aklan": "Visayas",
    "Bohol": "Visayas",
    "Surigao del Norte": "Mindanao",
    "Davao del Sur": "Mindanao",
    "Camiguin": "Mindanao",
    "Misamis Oriental": "Mindanao",
}
REGIONS = ("Luzon", "Visayas", "Mindanao")


class BookingError(Exception):
    """Base class for safe, guest-facing booking errors."""


class InvalidBookingError(BookingError):
    pass


class InvalidDateError(InvalidBookingError):
    """Raised when a stay date range is invalid or in the past."""


class InvalidGuestError(InvalidBookingError):
    """Raised when guest details or room capacity are invalid."""


class OverlappingBookingError(BookingError):
    """Raised when a requested room unit overlaps an active reservation."""


class RoomUnavailableError(OverlappingBookingError):
    pass


class DuplicateBookingError(BookingError):
    """Raised when a reservation form token has already created a booking."""


class InvalidLocationError(ValueError):
    """Raised when a hotel or landmark has invalid coordinates or metadata."""


class NearbyPlace:
    """A real-world visitor landmark near a fictional LuxeStay property."""

    CATEGORIES = (
        "Airport", "Beach", "Mall", "Restaurant/Food", "Tourist Attraction",
        "Hospital", "Port/Terminal",
    )
    TRAVEL_MODES = {"walk": "walk", "drive": "drive", "boat": "boat"}

    def __init__(self, name, category, latitude, longitude, travel_mode="drive"):
        if not name or category not in self.CATEGORIES:
            raise InvalidLocationError("Nearby places need a name and valid category.")
        self._latitude, self._longitude = Hotel.validate_coordinates(latitude, longitude)
        if travel_mode not in self.TRAVEL_MODES:
            raise InvalidLocationError("Nearby place travel mode is invalid.")
        self._name, self._category, self._travel_mode = name, category, travel_mode

    @property
    def name(self): return self._name
    @property
    def category(self): return self._category
    @property
    def latitude(self): return self._latitude
    @property
    def longitude(self): return self._longitude
    @property
    def nearby_places(self): return self._nearby_places
    @property
    def travel_mode(self): return self._travel_mode


class Room:
    """Base room type. Fields are private and exposed through read-only properties."""

    def __init__(
        self,
        room_id,
        hotel_id,
        destination,
        name,
        description,
        rate,
        capacity,
        size,
        features,
        inventory=3,
        images=None,
        amenities=None,
        bed_type="Queen",
        bed_size="Queen",
        bed_count=1,
    ):
        self._id = room_id
        self._hotel_id = hotel_id
        self._destination = destination
        self._name = name
        self._description = description
        self._base_rate = Decimal(str(rate)).quantize(Decimal("0.01"))
        self._capacity = int(capacity)
        self._size = size
        self._features = tuple(features)
        self._inventory = int(inventory)
        self._images = tuple(dict(image) for image in (images or ()))
        self._amenities = tuple(amenities or features)
        self._bed_type = bed_type
        self._bed_size = bed_size
        self._bed_count = int(bed_count)

    @property
    def id(self):
        return self._id

    @property
    def hotel_id(self):
        return self._hotel_id

    @property
    def destination(self):
        return self._destination

    @property
    def name(self):
        return self._name

    @property
    def description(self):
        return self._description

    @property
    def base_rate(self):
        return self._base_rate

    @property
    def formatted_rate(self):
        return format_php_number(self._base_rate)

    @property
    def capacity(self):
        return self._capacity

    @property
    def guest_icons(self):
        return ("guest",) * self._capacity

    @property
    def size(self):
        return self._size

    @property
    def features(self):
        return self._features

    @property
    def images(self):
        return self._images

    @property
    def amenities(self):
        return self._amenities

    @property
    def bed_type(self):
        return self._bed_type

    @property
    def bed_size(self):
        return self._bed_size

    @property
    def bed_count(self):
        return self._bed_count

    @property
    def main_image(self):
        return self.get_gallery()[0]

    def get_gallery(self):
        """Return this room's destination-specific, labeled local gallery."""
        return self._images or ({
            "path": "/static/images/room-placeholder.svg",
            "label": "Bedroom",
            "alt": f"{self._name} in {self._destination}, Philippines",
        },)

    @property
    def inventory(self):
        return self._inventory

    @property
    def category(self):
        return "Room"

    def calculate_rate(self, stay_date=None):
        """Polymorphic nightly pricing hook for concrete room categories."""
        return self._base_rate

    def quote(self, check_in, nights, room_count=1):
        if nights < 1 or room_count < 1:
            raise InvalidBookingError("Choose at least one night and one room.")
        return sum(
            (self.calculate_rate(check_in + timedelta(days=offset)) for offset in range(nights)),
            Decimal("0.00"),
        ).__mul__(room_count).quantize(Decimal("0.01"))


class StandardRoom(Room):
    @property
    def category(self):
        return "Standard Room"

    def calculate_rate(self, stay_date=None):
        """Standard rooms keep one transparent rate on every night."""
        return self._base_rate


class DeluxeRoom(Room):
    @property
    def category(self):
        return "Deluxe Room"

    def calculate_rate(self, stay_date=None):
        """Deluxe rooms add a disclosed 10% Friday/Saturday supplement."""
        if stay_date and stay_date.weekday() in (4, 5):
            return (self._base_rate * Decimal("1.10")).quantize(
                Decimal("0.01"), rounding=ROUND_HALF_UP
            )
        return self._base_rate


class SuiteRoom(DeluxeRoom):
    @property
    def category(self):
        return "Signature Suite"

    def calculate_rate(self, stay_date=None):
        """Signature suites keep their premium rate without a weekend surcharge."""
        return self._base_rate


class Hotel:
    """Fictional Philippine property with a small, typed room inventory."""

    def __init__(self, hotel_id, name, city, province, address, description, rooms, images,
                 latitude=None, longitude=None, nearby_places=()):
        self._id = hotel_id
        self._name = name
        self._city = city
        self._province = province
        self._address = address
        self._description = description
        self._destination = city
        self._images = tuple(dict(image) for image in images)
        self._rooms = tuple(rooms)
        if latitude is None or longitude is None:
            raise InvalidLocationError("Every hotel must have a latitude and longitude.")
        self._latitude, self._longitude = self.validate_coordinates(latitude, longitude)
        self._nearby_places = tuple(nearby_places)

    @staticmethod
    def validate_coordinates(latitude, longitude):
        try:
            latitude, longitude = float(latitude), float(longitude)
        except (TypeError, ValueError):
            raise InvalidLocationError("Coordinates must be numeric.")
        if not (-90 <= latitude <= 90 and -180 <= longitude <= 180):
            raise InvalidLocationError("Latitude or longitude is outside its valid range.")
        return latitude, longitude

    @staticmethod
    def calculate_distance(latitude1, longitude1, latitude2, longitude2):
        """Return great-circle distance in km using the Haversine formula."""
        lat1, lon1 = Hotel.validate_coordinates(latitude1, longitude1)
        lat2, lon2 = Hotel.validate_coordinates(latitude2, longitude2)
        lat_delta, lon_delta = radians(lat2 - lat1), radians(lon2 - lon1)
        a = sin(lat_delta / 2) ** 2 + cos(radians(lat1)) * cos(radians(lat2)) * sin(lon_delta / 2) ** 2
        return 6371.0088 * 2 * atan2(sqrt(a), sqrt(max(0, 1 - a)))

    def get_nearby_places(self):
        """Return nearby landmarks, nearest first, with distance and travel estimate."""
        speeds_kmh = {"walk": 4.5, "drive": 28, "boat": 25}
        results = []
        for place in self._nearby_places:
            distance = self.calculate_distance(self._latitude, self._longitude, place.latitude, place.longitude)
            minutes = max(3, ceil(distance / speeds_kmh[place.travel_mode] * 60))
            results.append({
                "name": place.name, "category": place.category,
                "latitude": place.latitude, "longitude": place.longitude,
                "travel_mode": place.travel_mode, "distance_km": distance,
                "distance_display": f"{distance:.1f} km",
                "travel_time": f"{minutes} min {place.travel_mode}",
            })
        return sorted(results, key=lambda item: item["distance_km"])

    def nearest_place(self, category):
        return next((place for place in self.get_nearby_places() if place["category"] == category), None)

    @property
    def latitude(self): return self._latitude
    @property
    def longitude(self): return self._longitude
    @property
    def directions_url(self):
        return f"https://www.google.com/maps/dir/?api=1&destination={self._latitude},{self._longitude}"

    @property
    def map_preview(self):
        """Small OSM static tile descriptor for card previews (no API key)."""
        zoom = 14
        scale = 2 ** zoom
        x = (self._longitude + 180) / 360 * scale
        lat_rad = radians(self._latitude)
        y = (1 - asinh(tan(lat_rad)) / pi) / 2 * scale
        tile_x, tile_y = int(x), int(y)
        return {
            "tile_url": f"https://tile.openstreetmap.org/{zoom}/{tile_x}/{tile_y}.png",
            "marker_left": (x - tile_x) * 100,
            "marker_top": (y - tile_y) * 100,
        }

    @property
    def id(self):
        return self._id

    @property
    def name(self):
        return self._name

    @property
    def city(self):
        return self._city

    @property
    def destination(self):
        return self._destination

    @property
    def images(self):
        return self._images

    def get_gallery(self):
        """Return this hotel's own local image set."""
        return self._images

    @property
    def province(self):
        return self._province

    @property
    def region(self):
        return REGION_BY_PROVINCE.get(self._province, "Luzon")

    @property
    def address(self):
        return self._address

    @property
    def location(self):
        return f"{self._city}, {self._province}, Philippines"

    @property
    def description(self):
        return self._description

    @property
    def image(self):
        return next(
            (image["path"] for image in self.get_gallery() if image["label"] == "View/Balcony"),
            self.get_gallery()[0]["path"],
        )

    @property
    def rooms(self):
        return self._rooms

    @property
    def min_rate(self):
        return min(room.base_rate for room in self._rooms)

    @property
    def max_rate(self):
        return max(room.base_rate for room in self._rooms)

    @property
    def rate_range(self):
        return f"₱{format_php_number(self.min_rate)}–₱{format_php_number(self.max_rate)}"

    @property
    def starting_rate(self):
        return f"₱{format_php_number(self.min_rate)}"

    @property
    def city_slug(self):
        return self._city.lower().replace(" ", "-")


def format_php_number(amount):
    """Format Decimal PHP values without converting money to binary floats."""
    value = Decimal(str(amount))
    if value == value.to_integral_value():
        return f"{value:,.0f}"
    return f"{value:,.2f}"


def _room(
    hotel_id, destination, suffix, room_class, name, rate, capacity, size, description, features
):
    labels = ("Bedroom", "Bathroom", "Living Area", "View/Balcony", "Amenities")
    image_names = ("bedroom", "bathroom", "living-area", "view", "amenities")
    images = tuple(
        {
            "path": f"/static/images/hotels/{hotel_id}/{suffix}/{file_name}.jpg",
            "label": label,
            "alt": f"{label} in the {name} in {destination}, Philippines",
        }
        for label, file_name in zip(labels, image_names)
    )
    if suffix == "standard":
        amenities = ("Wi-Fi", "Air conditioning", "Television", "Private bathroom", "Tea and coffee")
        bed_type, bed_size, bed_count = "Queen bed", "Queen", 1
    elif suffix == "deluxe":
        amenities = ("Wi-Fi", "Air conditioning", "Smart TV", "Private bathroom", "Minibar", "Balcony", "Rain shower")
        bed_type, bed_size, bed_count = "King bed", "King", 1
    else:
        amenities = ("Wi-Fi", "Air conditioning", "Smart TV", "Private bathroom", "Minibar", "Private balcony", "Separate living area", "Personal host")
        bed_type, bed_size, bed_count = "King bed", "King", 1
    return room_class(
        f"{hotel_id}-{suffix}",
        hotel_id,
        destination,
        name,
        description,
        rate,
        capacity,
        size,
        features,
        images=images,
        amenities=amenities,
        bed_type=bed_type,
        bed_size=bed_size,
        bed_count=bed_count,
    )


_SPECS = [
    (
        "cebu-grand",
        "LuxeStay Cebu Grand Hotel",
        "Cebu City",
        "Cebu",
        "Fictional corner of Escario Street, Cebu City",
        "A gracious city retreat close to Cebu's heritage district, with calm interiors and warm Visayan hospitality.",
        (1250, 2600, 4800),
    ),
    (
        "mactan-cove",
        "LuxeStay Mactan Cove Resort",
        "Mactan",
        "Cebu",
        "Fictional Punta Engaño coast, Lapu-Lapu City",
        "A low-key beachfront hideaway where the sea is never far and the mornings move at island pace.",
        (2900, 6800, 14500),
    ),
    (
        "moalboal-house",
        "LuxeStay Moalboal House",
        "Moalboal",
        "Cebu",
        "Fictional Panagsama Road, Moalboal",
        "A relaxed base for reef days, with shaded courtyards and easy access to the Moalboal shoreline.",
        (950, 2500, 7800),
    ),
    (
        "manila-heritage",
        "LuxeStay Manila Heritage Hotel",
        "Manila",
        "Metro Manila",
        "Fictional San Miguel district, Manila",
        "A contemporary address in the capital, pairing thoughtful comforts with a sense of old Manila.",
        (1800, 4300, 8800),
    ),
    (
        "makati-house",
        "LuxeStay Makati House",
        "Makati",
        "Metro Manila",
        "Fictional Legazpi Village, Makati City",
        "A polished urban stay steps from the galleries, gardens, and dining rooms of central Makati.",
        (3000, 7200, 16000),
    ),
    (
        "baguio-pines",
        "LuxeStay Baguio Pines Hotel",
        "Baguio City",
        "Benguet",
        "Fictional Outlook Drive, Baguio City",
        "A pine-framed retreat with cool mornings, a fireside lounge, and a quiet view over the hills.",
        (1400, 3200, 6500),
    ),
    (
        "tagaytay-ridge",
        "LuxeStay Tagaytay Ridge",
        "Tagaytay",
        "Cavite",
        "Fictional ridge road, Tagaytay City",
        "A breezy highland hideaway with generous balconies and distant views toward Taal Lake.",
        (2800, 6200, 14500),
    ),
    (
        "boracay-sands",
        "LuxeStay Boracay White Sands",
        "Boracay",
        "Aklan",
        "Fictional Station 1 shoreline, Boracay Island",
        "Barefoot luxury beside the famous white beach, with open-air dining and softly lit rooms.",
        (3500, 8500, 18500),
    ),
    (
        "elnido-tide",
        "LuxeStay El Nido Tide Resort",
        "El Nido",
        "Palawan",
        "Fictional Corong-Corong coast, El Nido",
        "A tranquil base beneath limestone cliffs, with an infinity pool and thoughtful island excursions.",
        (2600, 7200, 21000),
    ),
    (
        "coron-lagoon",
        "LuxeStay Coron Lagoon Lodge",
        "Coron",
        "Palawan",
        "Fictional Mount Tapyas foothills, Coron",
        "A quiet lodge with easy access to Coron Town, designed for long afternoons after a day on the water.",
        (1800, 5200, 12500),
    ),
    (
        "panglao-garden",
        "LuxeStay Panglao Garden Resort",
        "Panglao",
        "Bohol",
        "Fictional Danao coast, Panglao Island",
        "A garden-led island resort close to the sand, with natural textures and space to unwind.",
        (2300, 6400, 15500),
    ),
    (
        "siargao-palm",
        "LuxeStay Siargao Palm House",
        "Siargao",
        "Surigao del Norte",
        "Fictional General Luna, Siargao Island",
        "A laid-back palm grove stay near General Luna, balancing surf-town energy with restorative calm.",
        (1650, 5200, 12500),
    ),
    (
        "davao-city",
        "LuxeStay Davao City Hotel",
        "Davao City",
        "Davao del Sur",
        "Fictional Lanang district, Davao City",
        "A warm city base with a leafy courtyard, attentive service, and easy access to Davao's waterfront.",
        (1100, 3200, 7200),
    ),
    (
        "vigan-sample",
        "LuxeStay Vigan Sample Stay",
        "Vigan",
        "Ilocos Sur",
        "Fictional location in Vigan, Ilocos Sur",
        "A fictional sample stay in Vigan, included to demonstrate destination browsing in this simulator.",
        (1350, 2900, 5900),
    ),
    (
        "banaue-sample",
        "LuxeStay Banaue Sample Stay",
        "Banaue",
        "Ifugao",
        "Fictional location in Banaue, Ifugao",
        "A fictional sample stay in Banaue, included to demonstrate destination browsing in this simulator.",
        (1200, 2800, 6200),
    ),
    (
        "la-union-sample",
        "LuxeStay La Union Sample Stay",
        "San Juan",
        "La Union",
        "Fictional location in San Juan, La Union",
        "A fictional sample stay in La Union, included to demonstrate destination browsing in this simulator.",
        (1750, 3600, 7600),
    ),
    (
        "puerto-princesa-sample",
        "LuxeStay Puerto Princesa Sample Stay",
        "Puerto Princesa",
        "Palawan",
        "Fictional location in Puerto Princesa, Palawan",
        "A fictional sample stay in Puerto Princesa, included to demonstrate destination browsing in this simulator.",
        (1900, 4200, 8900),
    ),
    (
        "camiguin-sample",
        "LuxeStay Camiguin Sample Stay",
        "Camiguin",
        "Camiguin",
        "Fictional location in Camiguin",
        "A fictional sample stay in Camiguin, included to demonstrate destination browsing in this simulator.",
        (1600, 3500, 7400),
    ),
    (
        "cagayan-de-oro-sample",
        "LuxeStay Cagayan de Oro Sample Stay",
        "Cagayan de Oro",
        "Misamis Oriental",
        "Fictional location in Cagayan de Oro, Misamis Oriental",
        "A fictional sample stay in Cagayan de Oro, included to demonstrate destination browsing in this simulator.",
        (1500, 3300, 6900),
    ),
]

def _hotel_from_spec(spec):
    hotel_id, name, city, province, address, description, rates = spec
    rooms = (
        _room(
            hotel_id,
            city,
            "standard",
            StandardRoom,
            "Standard Room",
            rates[0],
            2,
            "24 m²",
            "A comfortable, thoughtfully appointed room with the essentials done beautifully.",
            ("Queen bed", "Air conditioning", "Private bathroom"),
        ),
        _room(
            hotel_id,
            city,
            "deluxe",
            DeluxeRoom,
            "Deluxe Room",
            rates[1],
            3,
            "36 m²",
            "More room to settle in, with elevated finishes and a little extra space to unwind.",
            ("King bed", "Lounge chair", "Rain shower"),
        ),
        _room(
            hotel_id,
            city,
            "suite",
            SuiteRoom,
            "Signature Suite",
            rates[2],
            4,
            "58 m²",
            "A generous suite with its own sitting area and the most considered touches in the house.",
            ("King bed", "Separate living area", "Personal host"),
        ),
    )
    latitude, longitude, location_address = HOTEL_LOCATION_DATA[hotel_id]
    places = tuple(NearbyPlace(*place) for place in nearby_specs(hotel_id))
    if city.casefold() not in location_address.casefold():
        location_address = f"{location_address}, {city}"
    if province.casefold() not in location_address.casefold():
        location_address = f"{location_address}, {province}"
    return Hotel(
        hotel_id,
        name,
        city,
        province,
        f"{location_address}, Philippines",
        description,
        rooms,
        rooms[0].get_gallery(),
        latitude,
        longitude,
        places,
    )


HOTELS = tuple(_hotel_from_spec(spec) for spec in _SPECS)
ROOMS = tuple(room for property_obj in HOTELS for room in property_obj.rooms)


@dataclass(frozen=True)
class Guest:
    name: str
    email: str
    country: str = "Philippines"

    def __post_init__(self):
        if len(self.name.strip()) < 2 or len(self.name) > 160:
            raise InvalidGuestError("Please enter your full name.")
        if "@" not in self.email or "." not in self.email.rsplit("@", 1)[-1]:
            raise InvalidGuestError("Please enter a valid email address.")
        if self.country != "Philippines":
            raise InvalidGuestError(
                "LuxeStay reservations are available in the Philippines only."
            )


@dataclass(frozen=True)
class Booking:
    reference: str
    hotel_id: str
    room_id: str
    guest: Guest
    check_in: date
    nights: int
    adults: int
    children: int
    room_count: int
    subtotal: Decimal
    additional_charges: Decimal = Decimal("0.00")

    @property
    def check_out(self):
        return self.check_in + timedelta(days=self.nights)

    @property
    def total(self):
        return (self.subtotal + self.additional_charges).quantize(Decimal("0.01"))


class HotelService:
    """Search, quote and reserve hotel inventory for Django views.

    Date holds are process-local to keep this educational simulator database-free.
    A lock ensures concurrent requests in one server process cannot overbook a room.
    """

    _holds = []
    _submission_tokens = {}
    _lock = RLock()

    def __init__(self, hotels=HOTELS):
        self._hotels = {hotel.id: hotel for hotel in hotels}
        self._rooms = {room.id: room for hotel in hotels for room in hotel.rooms}
        # Preserve the room URLs created by the first LuxeStay simulator version.
        self._room_aliases = {
            "garden-king": "cebu-grand-standard",
            "heritage-twin": "cebu-grand-standard",
            "ocean-suite": "mactan-cove-deluxe",
            "the-penthouse": "elnido-tide-suite",
        }

    def all_hotels(self):
        return tuple(self._hotels.values())

    def all_rooms(self):
        return tuple(self._rooms.values())

    def get_hotel(self, hotel_id):
        try:
            return self._hotels[hotel_id]
        except KeyError:
            raise KeyError("That fictional Philippine property was not found.")

    def get_room(self, room_id):
        try:
            return self._rooms[self._room_aliases.get(room_id, room_id)]
        except KeyError:
            raise KeyError("That room was not found.")

    def hotel_for_room(self, room):
        return self._hotels[room.hotel_id]

    def find_hotels(
        self, destination="", minimum=0, maximum=None, sort="recommended", region=""
    ):
        query = destination.strip().casefold()
        region_query = region.strip().casefold()
        maximum = int(maximum) if maximum not in (None, "") else None
        minimum = int(minimum or 0)
        results = [
            h
            for h in self._hotels.values()
            if (
                not query
                or query in h.city.casefold()
                or query in h.province.casefold()
                or query in h.name.casefold()
            )
            and (not region_query or h.region.casefold() == region_query)
            and any(
                rate >= minimum and (maximum is None or rate <= maximum)
                for rate in (room.base_rate for room in h.rooms)
            )
        ]
        if sort == "price_asc":
            results.sort(key=lambda h: (h.min_rate, h.name))
        elif sort == "price_desc":
            results.sort(key=lambda h: (-h.min_rate, h.name))
        elif query:
            results.sort(key=lambda h: (h.city.casefold() != query, h.name))
        return results

    def estimate(self, room, check_in, check_out, room_count=1):
        nights = (check_out - check_in).days
        if check_in < timezone.localdate():
            raise InvalidDateError("Check-in must be today or a future date.")
        if nights < 1 or nights > 30:
            raise InvalidDateError(
                "Check-out must be after check-in, with a stay of up to 30 nights."
            )
        if not 1 <= room_count <= 3:
            raise InvalidBookingError("Choose between 1 and 3 rooms.")
        return room.quote(check_in, nights, room_count)

    def available(self, room, check_in, check_out, room_count=1, exclude_reference=""):
        with self._lock:
            now = timezone.now()
            type(self)._holds[:] = [
                hold for hold in type(self)._holds if hold["expires_at"] > now
            ]
            type(self)._submission_tokens = {
                token: expiry
                for token, expiry in type(self)._submission_tokens.items()
                if expiry > now
            }
            used = sum(
                hold["room_count"]
                for hold in self._holds
                if hold["room_id"] == room.id
                and hold["reference"] != exclude_reference
                and check_in < hold["check_out"]
                and hold["check_in"] < check_out
            )
            return used + room_count <= room.inventory

    def create_booking(
        self,
        room,
        guest,
        check_in,
        check_out,
        adults,
        children,
        room_count,
        reference,
        idempotency_key="",
    ):
        nights = (check_out - check_in).days
        if adults < 1 or children < 0 or adults + children > room.capacity * room_count:
            raise InvalidGuestError(
                f"This selection accommodates up to {room.capacity * room_count} guests."
            )
        subtotal = self.estimate(room, check_in, check_out, room_count)
        with self._lock:
            if idempotency_key and idempotency_key in type(self)._submission_tokens:
                raise DuplicateBookingError(
                    "This reservation form has already been submitted. Check My Bookings for its estimate."
                )
            if not self.available(room, check_in, check_out, room_count):
                raise OverlappingBookingError(
                    "There are not enough rooms available for those dates."
                )
            booking = Booking(
                reference,
                room.hotel_id,
                room.id,
                guest,
                check_in,
                nights,
                adults,
                children,
                room_count,
                subtotal,
            )
            self._holds.append(
                {
                    "room_id": room.id,
                    "check_in": check_in,
                    "check_out": check_out,
                    "room_count": room_count,
                    "reference": reference,
                    "expires_at": timezone.now() + timedelta(days=7),
                }
            )
            if idempotency_key:
                type(self)._submission_tokens[
                    idempotency_key
                ] = timezone.now() + timedelta(days=7)
            return booking

    def release_booking(self, reference):
        with self._lock:
            type(self)._holds[:] = [
                hold for hold in type(self)._holds if hold["reference"] != reference
            ]


hotel = HotelService()

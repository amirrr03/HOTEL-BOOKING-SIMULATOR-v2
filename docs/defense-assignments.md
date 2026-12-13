# LuxeStay defense explanation assignments

These are topics assigned for the project defense. They identify the existing code each member should study and explain. They do not claim that the assigned member authored every listed file. Use the Git commit history and the team's own records when discussing actual contributions.

LLAGAS: Booking availability and overlap rules — `booking/domain.py` (`HotelService.available()`, `create_booking()`, `release_booking()`), `booking/views.py` (reservation creation and removal), `backend/django_api/catalog_api/bookings.py` (optional booking API).

PAGLINAWAN: Landing page, destination search, price filters, and responsive styling — `templates/booking/home.html`, `templates/booking/rooms.html`, `static/css/discovery.css`, `static/css/site.css`.

OLARTE: Guest details, sample payment, confirmation, and My Bookings flow — `templates/booking/booking_form.html`, `templates/booking/confirmation.html`, `templates/booking/my_bookings.html`, `static/js/site.js`, `booking/views.py`.

OCARIZA: Hotel and room data, galleries, and nearby locations — `booking/domain.py` (`Hotel`, `Room`, room subclasses), `booking/location_data.py`, `templates/booking/hotel_detail.html`, `templates/booking/room_detail.html`, `static/js/hotel-map.js`.

MENARD: Django setup, URL routing, tests, and local run instructions — `manage.py`, `luxestay/settings.py`, `luxestay/urls.py`, `booking/tests.py`, `README.md`.

For the live demonstration, each member can open the listed files, explain one request or user interaction end to end, and make a small change within their assigned section.

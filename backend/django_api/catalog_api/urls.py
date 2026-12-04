from django.urls import path

from . import bookings, views

urlpatterns = [
    path("bookings/quote", bookings.quote_booking, name="api_booking_quote"),
    path("bookings", bookings.create_booking, name="api_create_booking"),
    path("bookings/<str:reference>/status", bookings.booking_status, name="api_booking_status"),
    path("hotel", views.hotel, name="api_hotel"),
    path("rooms", views.rooms, name="api_rooms"),
    path("rooms/<slug:slug>", views.room, name="api_room"),
    path(
        "rooms/<slug:slug>/availability",
        views.availability,
        name="api_room_availability",
    ),
]

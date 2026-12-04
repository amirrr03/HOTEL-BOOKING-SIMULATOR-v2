from django.urls import include, path
from booking import views

urlpatterns = [
    path("api/v1/", include("catalog_api.urls")),
    path("", views.home, name="home"),
    path("rooms/", views.room_list, name="room_list"),
    path("hotels/<slug:hotel_id>/", views.hotel_detail, name="hotel_detail"),
    path("rooms/<slug:room_id>/", views.legacy_room_detail, name="room_detail"),
    path("book/<slug:room_id>/", views.booking_form, name="booking_form"),
    path("confirmation/", views.confirmation, name="confirmation"),
    path("my-bookings/", views.my_bookings, name="my_bookings"),
    path(
        "my-bookings/<str:reference>/cancel/",
        views.cancel_booking,
        name="cancel_booking",
    ),
]

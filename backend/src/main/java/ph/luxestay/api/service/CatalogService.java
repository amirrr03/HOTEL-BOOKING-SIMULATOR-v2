package ph.luxestay.api.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.luxestay.api.dto.*;
import ph.luxestay.api.model.*;
import ph.luxestay.api.repository.*;
import ph.luxestay.api.model.BookingStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class CatalogService {
    private final HotelRepository hotels;
    private final RoomRepository rooms;
    private final RoomUnitRepository units;
    private final BlockedDateRepository blocks;
    private final BookingRepository bookings;

    public CatalogService(HotelRepository hotels, RoomRepository rooms, RoomUnitRepository units, BlockedDateRepository blocks, BookingRepository bookings) {
        this.hotels = hotels;
        this.rooms = rooms;
        this.units = units;
        this.blocks = blocks;
        this.bookings = bookings;
    }

    public HotelView hotel() {
        Hotel h = hotels.findAll().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("HOTEL_NOT_CONFIGURED", "Hotel profile is not configured yet."));
        return new HotelView(h.getId(), h.getName(), h.getDescription(), h.getAddress(), h.getLatitude(), h.getLongitude(), h.getPhone(), h.getEmail(), h.getTimezone());
    }

    public List<RoomView> listRooms(Integer guests, BigDecimal maxPrice, LocalDate checkIn, LocalDate checkOut) {
        List<Room> result;
        if (guests != null && maxPrice != null) result = rooms.findByActiveTrueAndMaxGuestsGreaterThanEqualAndPricePerNightLessThanEqualOrderByPricePerNightAsc(guests, maxPrice);
        else if (guests != null) result = rooms.findByActiveTrueAndMaxGuestsGreaterThanEqualAndPricePerNightLessThanEqualOrderByPricePerNightAsc(guests, new BigDecimal("9999999999.99"));
        else if (maxPrice != null) result = rooms.findByActiveTrueAndMaxGuestsGreaterThanEqualAndPricePerNightLessThanEqualOrderByPricePerNightAsc(1, maxPrice);
        else result = rooms.findByActiveTrueOrderByPricePerNightAsc();
        return result.stream().filter(r -> checkIn == null || hasAvailability(r, checkIn, checkOut))
                .map(r -> toView(r, checkIn == null ? null : true)).toList();
    }

    public RoomView room(String slug) {
        return toView(rooms.findBySlugAndActiveTrue(slug)
                .orElseThrow(() -> new NotFoundException("ROOM_NOT_FOUND", "Room was not found.")), null);
    }

    public AvailabilityView availability(String slug, LocalDate from, LocalDate to) {
        Room room = rooms.findBySlugAndActiveTrue(slug)
                .orElseThrow(() -> new NotFoundException("ROOM_NOT_FOUND", "Room was not found."));
        List<AvailabilityView.DayView> days = from.datesUntil(to).map(date ->
                new AvailabilityView.DayView(date, hasAvailability(room, date, date.plusDays(1)))).toList();
        return new AvailabilityView(slug, from, to, days);
    }

    private boolean hasAvailability(Room room, LocalDate start, LocalDate end) {
        List<RoomUnit> activeUnits = units.findByRoom_IdAndActiveTrue(room.getId());
        if (activeUnits.isEmpty()) return false;
        List<UUID> ids = activeUnits.stream().map(RoomUnit::getId).toList();
        Set<UUID> blocked = blocks.findByRoomUnit_IdInAndStartDateLessThanAndEndDateGreaterThan(ids, end, start)
                .stream().map(b -> b.getRoomUnit().getId()).collect(Collectors.toSet());
        Set<UUID> occupied = bookings.findOccupiedUnits(ids, List.of(BookingStatus.PENDING, BookingStatus.CONFIRMED, BookingStatus.RESCHEDULED), start, end);
        Set<UUID> rescheduleHolds=bookings.findUnitsHeldByReschedule(ids,start,end);
        return ids.stream().anyMatch(id -> !blocked.contains(id) && !occupied.contains(id) && !rescheduleHolds.contains(id));
    }

    private RoomView toView(Room r, Boolean available) {
        return new RoomView(r.getId(), r.getSlug(), r.getName(), r.getDescription(), r.getMaxGuests(), r.getPricePerNight(),
                r.getImages().stream().map(i -> new RoomView.ImageView(i.getImageUrl(), i.getAltText(), i.getSortOrder())).toList(),
                r.getBeds().stream().map(b -> new RoomView.BedView(b.getBedType(), b.getSize(), b.getCount(), b.getIllustrationUrl())).toList(),
                r.getAmenities().stream().map(RoomAmenity::getName).toList(), available);
    }
}

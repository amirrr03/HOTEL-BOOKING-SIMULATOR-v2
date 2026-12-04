package ph.luxestay.api.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.luxestay.api.dto.BookingQuoteView;
import ph.luxestay.api.model.*;
import ph.luxestay.api.repository.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class BookingQuoteService {
    private static final List<BookingStatus> ACTIVE = List.of(BookingStatus.PENDING, BookingStatus.CONFIRMED, BookingStatus.RESCHEDULED);
    private final RoomRepository rooms;
    private final RoomUnitRepository units;
    private final BlockedDateRepository blocks;
    private final BookingRepository bookings;

    public BookingQuoteService(RoomRepository rooms, RoomUnitRepository units, BlockedDateRepository blocks, BookingRepository bookings) {
        this.rooms = rooms; this.units = units; this.blocks = blocks; this.bookings = bookings;
    }

    public BookingQuoteView quote(String roomSlug, LocalDate checkIn, LocalDate checkOut, int guests) {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Manila"));
        if (checkIn.isBefore(today) || !checkOut.isAfter(checkIn)) throw new IllegalArgumentException("Choose a valid future date range.");
        long nights = java.time.temporal.ChronoUnit.DAYS.between(checkIn, checkOut);
        if (nights > 30) throw new IllegalArgumentException("A booking can be at most 30 nights in this release.");
        Room room = rooms.findBySlugAndActiveTrue(roomSlug).orElseThrow(() -> new NotFoundException("ROOM_NOT_FOUND", "Room was not found."));
        if (guests < 1 || guests > room.getMaxGuests()) throw new IllegalArgumentException("Guest count exceeds this room's capacity.");
        List<UUID> ids = units.findByRoom_IdAndActiveTrue(room.getId()).stream().map(RoomUnit::getId).toList();
        boolean available = false;
        if (!ids.isEmpty()) {
            Set<UUID> blocked = blocks.findByRoomUnit_IdInAndStartDateLessThanAndEndDateGreaterThan(ids, checkOut, checkIn)
                    .stream().map(block -> block.getRoomUnit().getId()).collect(java.util.stream.Collectors.toSet());
            Set<UUID> occupied = bookings.findOccupiedUnits(ids, ACTIVE, checkIn, checkOut);
            available = ids.stream().anyMatch(id -> !blocked.contains(id) && !occupied.contains(id));
        }
        BigDecimal nightly = room.getPricePerNight();
        BigDecimal total = nightly.multiply(BigDecimal.valueOf(nights)).setScale(2, RoundingMode.UNNECESSARY);
        return new BookingQuoteView(room.getSlug(), room.getName(), checkIn, checkOut, guests, nights, nightly, total, available);
    }
}

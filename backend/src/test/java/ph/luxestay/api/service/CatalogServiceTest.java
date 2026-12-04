package ph.luxestay.api.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ph.luxestay.api.model.BookingStatus;
import ph.luxestay.api.model.Room;
import ph.luxestay.api.model.RoomUnit;
import ph.luxestay.api.repository.BlockedDateRepository;
import ph.luxestay.api.repository.BookingRepository;
import ph.luxestay.api.repository.HotelRepository;
import ph.luxestay.api.repository.RoomRepository;
import ph.luxestay.api.repository.RoomUnitRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CatalogServiceTest {
    private HotelRepository hotels;
    private RoomRepository rooms;
    private RoomUnitRepository units;
    private BlockedDateRepository blocks;
    private BookingRepository bookings;
    private CatalogService catalog;

    @BeforeEach
    void setUp() {
        hotels = mock(HotelRepository.class);
        rooms = mock(RoomRepository.class);
        units = mock(RoomUnitRepository.class);
        blocks = mock(BlockedDateRepository.class);
        bookings = mock(BookingRepository.class);
        catalog = new CatalogService(hotels, rooms, units, blocks, bookings);
    }

    @Test
    void roomTypeIsAvailableWhenOnePhysicalUnitIsFreeForTheWholeStay() {
        UUID roomId = UUID.randomUUID();
        UUID occupiedUnitId = UUID.randomUUID();
        UUID freeUnitId = UUID.randomUUID();
        Room room = room(roomId);
        RoomUnit occupiedUnit = unit(occupiedUnitId);
        RoomUnit freeUnit = unit(freeUnitId);
        LocalDate checkIn = LocalDate.parse("2027-01-10");
        LocalDate checkOut = LocalDate.parse("2027-01-12");

        when(rooms.findByActiveTrueAndMaxGuestsGreaterThanEqualAndPricePerNightLessThanEqualOrderByPricePerNightAsc(2, new java.math.BigDecimal("9999999999.99")))
                .thenReturn(List.of(room));
        when(units.findByRoom_IdAndActiveTrue(roomId)).thenReturn(List.of(occupiedUnit, freeUnit));
        when(blocks.findByRoomUnit_IdInAndStartDateLessThanAndEndDateGreaterThan(anyList(), eq(checkOut), eq(checkIn)))
                .thenReturn(List.of());
        when(bookings.findOccupiedUnits(anyList(), anyList(), eq(checkIn), eq(checkOut))).thenReturn(Set.of(occupiedUnitId));
        when(bookings.findUnitsHeldByReschedule(anyList(), eq(checkIn), eq(checkOut))).thenReturn(Set.of());

        var result = catalog.listRooms(2, null, checkIn, checkOut);

        assertEquals(1, result.size());
        assertTrue(result.get(0).available());
    }

    @Test
    void availabilityCalendarReturnsOneEntryPerNightAndUsesExclusiveCheckout() {
        UUID roomId = UUID.randomUUID();
        UUID unitId = UUID.randomUUID();
        Room room = room(roomId);
        RoomUnit physicalUnit = unit(unitId);
        when(rooms.findBySlugAndActiveTrue("garden-queen")).thenReturn(Optional.of(room));
        when(units.findByRoom_IdAndActiveTrue(roomId)).thenReturn(List.of(physicalUnit));
        when(blocks.findByRoomUnit_IdInAndStartDateLessThanAndEndDateGreaterThan(anyList(), any(), any()))
                .thenReturn(List.of());
        when(bookings.findOccupiedUnits(anyList(), eq(List.of(BookingStatus.PENDING, BookingStatus.CONFIRMED, BookingStatus.RESCHEDULED)),
                eq(LocalDate.parse("2027-01-10")), eq(LocalDate.parse("2027-01-11"))))
                .thenReturn(Set.of(unitId));
        when(bookings.findOccupiedUnits(anyList(), eq(List.of(BookingStatus.PENDING, BookingStatus.CONFIRMED, BookingStatus.RESCHEDULED)),
                eq(LocalDate.parse("2027-01-11")), eq(LocalDate.parse("2027-01-12"))))
                .thenReturn(Set.of());
        when(bookings.findUnitsHeldByReschedule(anyList(), any(), any())).thenReturn(Set.of());

        var result = catalog.availability("garden-queen", LocalDate.parse("2027-01-10"), LocalDate.parse("2027-01-12"));

        assertEquals(2, result.days().size());
        assertFalse(result.days().get(0).available());
        assertTrue(result.days().get(1).available());
        assertEquals(LocalDate.parse("2027-01-11"), result.days().get(1).date());
    }

    @Test
    void roomWithoutPhysicalUnitsIsUnavailable() {
        UUID roomId = UUID.randomUUID();
        Room room = room(roomId);
        when(rooms.findBySlugAndActiveTrue("empty-room")).thenReturn(Optional.of(room));
        when(units.findByRoom_IdAndActiveTrue(roomId)).thenReturn(List.of());

        var result = catalog.availability("empty-room", LocalDate.parse("2027-01-10"), LocalDate.parse("2027-01-11"));

        assertEquals(1, result.days().size());
        assertFalse(result.days().get(0).available());
        verifyNoInteractions(blocks, bookings);
    }

    private static RoomUnit unit(UUID id) {
        RoomUnit unit = mock(RoomUnit.class);
        when(unit.getId()).thenReturn(id);
        return unit;
    }

    private static Room room(UUID id) {
        Room room = mock(Room.class);
        when(room.getId()).thenReturn(id);
        when(room.getImages()).thenReturn(List.of());
        when(room.getBeds()).thenReturn(List.of());
        when(room.getAmenities()).thenReturn(List.of());
        return room;
    }
}

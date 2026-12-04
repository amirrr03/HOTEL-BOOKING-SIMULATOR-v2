package ph.luxestay.api.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import ph.luxestay.api.model.Booking;
import ph.luxestay.api.model.RoomUnit;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BookingNotificationServiceTest {
    @Test
    void paidConfirmationAddsInAppRoomNumberOnlyToTheLinkedCustomer() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Booking booking = mock(Booking.class);
        RoomUnit unit = mock(RoomUnit.class);
        UUID bookingId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        when(booking.getId()).thenReturn(bookingId);
        when(booking.getCustomerUserId()).thenReturn(customerId);
        when(booking.getReference()).thenReturn("LXS-BOOKING-1");
        when(booking.getGuestEmail()).thenReturn("guest@example.com");
        when(booking.getGuestPhone()).thenReturn("+639171234567");
        when(booking.getRoomUnit()).thenReturn(unit);
        when(unit.getRoomNumber()).thenReturn("402");

        new BookingNotificationService(jdbc, false).enqueueConfirmation(booking);

        verify(jdbc).update(contains("insert into customer_notification"), eq(customerId), eq(bookingId),
                eq("BOOKING_CONFIRMED"), eq("Reservation confirmed"), contains("room number is 402"));
        verify(jdbc, times(2)).update(startsWith("insert into notification"), any(), any(), any(), any(), any());
    }

    @Test
    void guestReservationDoesNotCreateAnAccountNotification() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Booking booking = mock(Booking.class);
        when(booking.getId()).thenReturn(UUID.randomUUID());
        when(booking.getCustomerUserId()).thenReturn(null);
        when(booking.getGuestEmail()).thenReturn("guest@example.com");
        when(booking.getGuestPhone()).thenReturn("+639171234567");
        when(booking.getRoomUnit()).thenReturn(null);

        new BookingNotificationService(jdbc, false).enqueueConfirmation(booking);

        verify(jdbc, never()).update(contains("insert into customer_notification"), any(), any(), any(), any(), any());
    }

    @Test
    void accessCodesAreReleasedOnlyAfterManualProvisioningForPaidActiveBookings() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<UUID>>any())).thenReturn(List.of());

        new BookingNotificationService(jdbc, true).releaseDueAccessCodes();

        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), org.mockito.ArgumentMatchers.<RowMapper<UUID>>any());
        assertTrue(sql.getValue().contains("c.provisioned_at is not null"));
        assertTrue(sql.getValue().contains("p.status in ('PAID','PARTIALLY_REFUNDED')"));
        assertTrue(sql.getValue().contains("c.revoked_at is null"));
    }
}

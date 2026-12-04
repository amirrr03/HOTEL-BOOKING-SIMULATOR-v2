package ph.luxestay.api.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import ph.luxestay.api.model.Booking;
import ph.luxestay.api.model.BookingStatus;
import ph.luxestay.api.repository.BookingPaymentRepository;
import ph.luxestay.api.repository.BookingRepository;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CancellationIdempotencyTest {
    @Test
    void repeatedCancellationReturnsRecordedRefundWithoutCallingPaymentOrNotificationsAgain() {
        BookingRepository bookings = mock(BookingRepository.class);
        BookingPaymentRepository payments = mock(BookingPaymentRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PayMongoGateway gateway = mock(PayMongoGateway.class);
        BookingNotificationService notifications = mock(BookingNotificationService.class);
        PhysicalLockActionService physicalLockActions = mock(PhysicalLockActionService.class);
        Booking booking = mock(Booking.class);
        String reference = "LXS-CANCELLED";
        UUID customer = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();
        when(bookings.lockByReferenceAndCustomer(reference, customer)).thenReturn(Optional.of(booking));
        when(booking.getId()).thenReturn(bookingId);
        when(booking.getReference()).thenReturn(reference);
        when(booking.getStatus()).thenReturn(BookingStatus.CANCELLED);
        when(jdbc.queryForObject(anyString(), eq(BigDecimal.class), eq(bookingId)))
                .thenReturn(new BigDecimal("1250.00"));

        var result = new CancellationService(bookings, payments, jdbc, gateway, notifications, physicalLockActions,
                mock(PaymentAuditLog.class))
                .cancel(reference, customer, "duplicate request");

        assertEquals("CANCELLED", result.status());
        assertEquals(new BigDecimal("1250.00"), result.refundAmount());
        verifyNoInteractions(payments, gateway, notifications);
    }
}

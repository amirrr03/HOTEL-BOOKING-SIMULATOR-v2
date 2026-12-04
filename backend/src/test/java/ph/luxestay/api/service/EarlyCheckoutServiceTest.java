package ph.luxestay.api.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import ph.luxestay.api.model.Booking;
import ph.luxestay.api.model.BookingPayment;
import ph.luxestay.api.model.BookingStatus;
import ph.luxestay.api.model.PaymentStatus;
import ph.luxestay.api.repository.BookingPaymentRepository;
import ph.luxestay.api.repository.BookingRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EarlyCheckoutServiceTest {
    private static final ZoneId HOTEL_ZONE = ZoneId.of("Asia/Manila");
    private static final UUID BOOKING_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID PAYMENT_ID = UUID.randomUUID();
    private static final String REFERENCE = "LXS-EARLY-CHECKOUT";
    private BookingRepository bookings;
    private BookingPaymentRepository payments;
    private JdbcTemplate jdbc;
    private Booking booking;
    private BookingPayment payment;
    private EarlyCheckoutService service;
    private LocalDate today;

    @BeforeEach
    void setUp() {
        today = LocalDate.now(HOTEL_ZONE);
        bookings = mock(BookingRepository.class);
        payments = mock(BookingPaymentRepository.class);
        jdbc = mock(JdbcTemplate.class);
        booking = mock(Booking.class);
        payment = mock(BookingPayment.class);
        when(booking.getId()).thenReturn(BOOKING_ID);
        when(booking.getReference()).thenReturn(REFERENCE);
        when(booking.getStatus()).thenReturn(BookingStatus.CONFIRMED);
        when(booking.getCheckIn()).thenReturn(today.minusDays(2));
        when(booking.getCheckOut()).thenReturn(today.plusDays(3));
        when(booking.getPricePerNightSnapshot()).thenReturn(new BigDecimal("1000.00"));
        when(booking.getTotalAmount()).thenReturn(new BigDecimal("5000.00"));
        when(payment.getStatus()).thenReturn(PaymentStatus.PAID);
        when(payment.getAmount()).thenReturn(new BigDecimal("5000.00"));
        when(payment.getProviderPaymentId()).thenReturn("pay_original");
        when(bookings.findByReferenceAndCustomerUserId(REFERENCE, CUSTOMER_ID)).thenReturn(Optional.of(booking));
        when(bookings.lockByReferenceAndCustomer(REFERENCE, CUSTOMER_ID)).thenReturn(Optional.of(booking));
        when(payments.findByBooking_Id(BOOKING_ID)).thenReturn(Optional.of(payment));
        service = new EarlyCheckoutService(bookings, payments, jdbc,
                mock(BookingNotificationService.class), mock(AccessCredentialService.class), mock(PaymentAuditLog.class));
    }

    @Test
    void previewUsesConfiguredPercentAndOnlyUnusedNights() {
        when(jdbc.queryForObject(contains("early_checkout_refund_percent"), eq(BigDecimal.class)))
                .thenReturn(new BigDecimal("50.00"));
        when(jdbc.queryForObject(contains("select greatest"), eq(BigDecimal.class), eq(BOOKING_ID)))
                .thenReturn(new BigDecimal("5000.00"));

        var preview = service.preview(REFERENCE, CUSTOMER_ID, today.plusDays(1));

        assertEquals(2, preview.unusedNights());
        assertEquals(new BigDecimal("1000.00"), preview.refundAmount());
        assertEquals(new BigDecimal("50.00"), preview.refundPercent());
    }

    @Test
    void previewDefaultsToNoEarlyCheckoutRefundWhenPolicyIsZero() {
        when(jdbc.queryForObject(contains("early_checkout_refund_percent"), eq(BigDecimal.class)))
                .thenReturn(BigDecimal.ZERO);
        when(jdbc.queryForObject(contains("select greatest"), eq(BigDecimal.class), eq(BOOKING_ID)))
                .thenReturn(new BigDecimal("5000.00"));

        var preview = service.preview(REFERENCE, CUSTOMER_ID, today);

        assertEquals(3, preview.unusedNights());
        assertEquals(BigDecimal.ZERO.setScale(2), preview.refundAmount());
    }

    @Test
    void shorteningPersistsHistoryAndQueuesRefundForNormalProcessing() {
        when(jdbc.queryForObject(contains("early_checkout_refund_percent"), eq(BigDecimal.class)))
                .thenReturn(new BigDecimal("50.00"));
        when(jdbc.queryForObject(contains("select greatest"), eq(BigDecimal.class), eq(BOOKING_ID)))
                .thenReturn(new BigDecimal("5000.00"));
        when(jdbc.queryForObject(contains("select id from booking_payment"), eq(UUID.class), eq(BOOKING_ID)))
                .thenReturn(PAYMENT_ID);

        var result = service.shorten(REFERENCE, CUSTOMER_ID, today.plusDays(1));

        assertEquals(today.plusDays(1), result.newCheckOut());
        assertEquals(new BigDecimal("1000.00"), result.refundAmount());
        verify(booking).shortenStay(today.plusDays(1));
        verify(payment).markRefundPending("pay_original");
        verify(jdbc).update(contains("insert into early_checkout_history"), any(), eq(BOOKING_ID), eq(CUSTOMER_ID),
                eq(today.plusDays(3)), eq(today.plusDays(1)), eq(2), any(), any(), eq(new BigDecimal("1000.00")));
        verify(jdbc).update(contains("insert into refund"), any(), eq(BOOKING_ID), eq(PAYMENT_ID),
                eq(new BigDecimal("1000.00")), eq("Early checkout unused-night refund"), startsWith("early-checkout-"));
    }

    @Test
    void checkoutDateCannotExtendOrRemainUnchanged() {
        assertThrows(IllegalArgumentException.class,
                () -> service.preview(REFERENCE, CUSTOMER_ID, today.plusDays(3)));
        verifyNoInteractions(jdbc);
    }
}

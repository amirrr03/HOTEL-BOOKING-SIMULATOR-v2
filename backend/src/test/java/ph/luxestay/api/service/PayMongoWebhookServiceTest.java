package ph.luxestay.api.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ph.luxestay.api.config.PayMongoProperties;
import ph.luxestay.api.model.*;
import ph.luxestay.api.repository.*;
import org.springframework.web.client.RestClient;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PayMongoWebhookServiceTest {
    private static final String SECRET = "webhook-test-secret";
    private static final String REFERENCE = "LXS-1234567890ABCDEF";
    private BookingRepository bookings;
    private BookingPaymentRepository payments;
    private PaymentWebhookEventRepository events;
    private Booking booking;
    private BookingPayment payment;
    private PayMongoWebhookService service;

    @BeforeEach
    void setUp() {
        PayMongoProperties properties = new PayMongoProperties();
        properties.setWebhookSecret(SECRET);
        properties.setSecretKey("sk_test_webhook_test_key");
        PayMongoGateway gateway = new PayMongoGateway(RestClient.builder().build(), properties);
        bookings = mock(BookingRepository.class);
        payments = mock(BookingPaymentRepository.class);
        events = mock(PaymentWebhookEventRepository.class);
        booking = mock(Booking.class);
        payment = mock(BookingPayment.class);
        when(booking.getId()).thenReturn(UUID.randomUUID());
        when(booking.getStatus()).thenReturn(BookingStatus.PENDING);
        when(bookings.lockByReference(REFERENCE)).thenReturn(Optional.of(booking));
        when(payments.findByBooking_Id(any())).thenReturn(Optional.of(payment));
        when(payment.getProvider()).thenReturn("PAYMONGO");
        when(payment.getStatus()).thenReturn(PaymentStatus.PENDING);
        when(payment.getAmount()).thenReturn(new BigDecimal("5000.00"));
        when(events.insertIfAbsent(any(), anyString(), anyString())).thenReturn(1);
        service = new PayMongoWebhookService(gateway, new ObjectMapper(), events, bookings, payments,
                mock(BookingNotificationService.class), mock(AccessCredentialService.class), mock(JdbcTemplate.class),
                mock(RoomUnitRepository.class), mock(PaymentAuditLog.class));
    }

    @Test
    void confirmsOnlyAValidPaidEventWithMatchingPhpAmount() throws Exception {
        byte[] body = payload("500000", "PHP").getBytes(StandardCharsets.UTF_8);
        service.accept(body, hmac(body));
        verify(payment).setCheckoutSession("cs_1", "https://checkout.paymongo.com/cs_1");
        verify(payment).markPaid("pay_1");
        verify(booking).confirm();
        verify(events).setProcessed("evt_1");
    }

    @Test
    void duplicateProviderEventsAreAcknowledgedWithoutBookingMutation() throws Exception {
        when(events.insertIfAbsent(any(), anyString(), anyString())).thenReturn(0);
        byte[] body = payload("500000", "PHP").getBytes(StandardCharsets.UTF_8);
        service.accept(body, hmac(body));
        verifyNoInteractions(bookings, payments);
    }

    @Test
    void amountMismatchNeverConfirmsTheBooking() throws Exception {
        byte[] body = payload("499999", "PHP").getBytes(StandardCharsets.UTF_8);
        service.accept(body, hmac(body));
        verify(payment).markRefundPending("pay_1");
        verify(booking).expire();
        verify(booking, never()).confirm();
    }

    @Test
    void rejectsALiveEventWhenConfiguredForTestMode() throws Exception {
        byte[] body = payload("500000", "PHP").replace("\"livemode\":false", "\"livemode\":true").getBytes(StandardCharsets.UTF_8);
        assertThrows(PaymentWebhookException.class, () -> service.accept(body, hmac(body)));
        verifyNoInteractions(bookings, payments, events);
    }

    @Test
    void rejectsAnUnsignedRequestBeforeReadingPaymentState() {
        assertThrows(PaymentWebhookException.class, () -> service.accept("{}".getBytes(StandardCharsets.UTF_8), "bad"));
        verifyNoInteractions(bookings, payments, events);
    }

    private static String payload(String amount, String currency) {
        return """
                {"data":{"id":"evt_1","attributes":{"type":"checkout_session.payment.paid","livemode":false,"data":{"id":"cs_1","attributes":{"reference_number":"%s","checkout_url":"https://checkout.paymongo.com/cs_1","payments":[{"id":"pay_1","attributes":{"amount":%s,"currency":"%s","status":"paid"}}]}}}}}
                """.formatted(REFERENCE, amount, currency);
    }

    private static String hmac(byte[] body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(body));
    }
}

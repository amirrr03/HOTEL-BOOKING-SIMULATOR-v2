package ph.luxestay.api.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "booking_payment")
public class BookingPayment {
    @Id private UUID id = UUID.randomUUID();
    @OneToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "booking_id", nullable = false, unique = true) private Booking booking;
    @Column(nullable = false, length = 20) private String provider;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private PaymentStatus status = PaymentStatus.PENDING;
    @Column(nullable = false, precision = 12, scale = 2) private BigDecimal amount;
    @Column(nullable = false, length = 3) private String currency = "PHP";
    @Column(name = "provider_checkout_session_id", unique = true, length = 100) private String providerCheckoutSessionId;
    @Column(name = "provider_payment_id", unique = true, length = 100) private String providerPaymentId;
    @Column(name = "checkout_url", columnDefinition = "text") private String checkoutUrl;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt = Instant.now();
    @Column(name = "updated_at", nullable = false) private Instant updatedAt = Instant.now();

    protected BookingPayment() {}
    public BookingPayment(Booking booking, String provider, BigDecimal amount) {
        this.booking = booking; this.provider = provider; this.amount = amount;
    }
    public void setCheckoutSession(String sessionId, String url) { providerCheckoutSessionId = sessionId; checkoutUrl = url; updatedAt = Instant.now(); }
    public void markPaid(String paymentId) { status = PaymentStatus.PAID; providerPaymentId = paymentId; updatedAt = Instant.now(); }
    public void setCapturedAmount(BigDecimal capturedAmount) { amount = capturedAmount.setScale(2, java.math.RoundingMode.UNNECESSARY); updatedAt = Instant.now(); }
    public void addCapturedAmount(BigDecimal capturedAmount) { amount=amount.add(capturedAmount).setScale(2,java.math.RoundingMode.UNNECESSARY); updatedAt=Instant.now(); }
    public void markFailed() { status = PaymentStatus.FAILED; updatedAt = Instant.now(); }
    public void markRefundPending(String paymentId) { status = PaymentStatus.REFUND_PENDING; providerPaymentId = paymentId; updatedAt = Instant.now(); }
    public void markRefunded() { status = PaymentStatus.REFUNDED; updatedAt = Instant.now(); }
    public void markPartiallyRefunded() { status = PaymentStatus.PARTIALLY_REFUNDED; updatedAt = Instant.now(); }
    public void restoreAfterFailedRefund() { status = PaymentStatus.PAID; updatedAt = Instant.now(); }
    public Booking getBooking() { return booking; }
    public UUID getId() { return id; }
    public String getProvider() { return provider; }
    public PaymentStatus getStatus() { return status; }
    public BigDecimal getAmount() { return amount; }
    public String getProviderCheckoutSessionId() { return providerCheckoutSessionId; }
    public String getProviderPaymentId() { return providerPaymentId; }
    public String getCheckoutUrl() { return checkoutUrl; }
}

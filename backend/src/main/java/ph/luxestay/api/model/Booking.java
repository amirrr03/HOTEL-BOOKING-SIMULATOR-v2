package ph.luxestay.api.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "booking")
public class Booking {
    @Id private UUID id = UUID.randomUUID();
    @Column(nullable = false, unique = true, length = 40) private String reference;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "room_unit_id", nullable = false) private RoomUnit roomUnit;
    @Column(name = "room_name_snapshot", nullable = false, length = 160) private String roomNameSnapshot;
    @Column(name = "check_in", nullable = false) private LocalDate checkIn;
    @Column(name = "check_out", nullable = false) private LocalDate checkOut;
    @Column(name = "guest_count", nullable = false) private int guestCount;
    @Column(name = "guest_name", nullable = false, length = 160) private String guestName;
    @Column(name = "guest_email", nullable = false, length = 254) private String guestEmail;
    @Column(name = "guest_phone", nullable = false, length = 30) private String guestPhone;
    @Column(name = "price_per_night_snapshot", nullable = false, precision = 12, scale = 2) private BigDecimal pricePerNightSnapshot;
    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2) private BigDecimal totalAmount;
    @Column(nullable = false, length = 3) private String currency = "PHP";
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private BookingStatus status = BookingStatus.PENDING;
    @Enumerated(EnumType.STRING) @Column(name = "payment_method", nullable = false, length = 12) private PaymentMethod paymentMethod;
    @Column(name = "hold_expires_at", nullable = false) private Instant holdExpiresAt;
    @Column(name = "privacy_consent_at", nullable = false) private Instant privacyConsentAt;
    @Column(name = "terms_accepted_at", nullable = false) private Instant termsAcceptedAt;
    @Column(name = "client_request_key", nullable = false, unique = true, length = 128) private String clientRequestKey;
    @Column(name = "request_fingerprint", nullable = false, length = 64) private String requestFingerprint;
    @Column(name = "status_access_token_hash", nullable = false, length = 64) private String statusAccessTokenHash;
    @Column(name = "customer_user_id") private UUID customerUserId;
    @Column(name = "cancelled_by", length = 16) private String cancelledBy;
    @Column(name = "cancellation_reason", length = 500) private String cancellationReason;
    @Column(name = "cancelled_at") private Instant cancelledAt;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt = Instant.now();
    @Column(name = "updated_at", nullable = false) private Instant updatedAt = Instant.now();

    protected Booking() {}

    public Booking(String reference, RoomUnit roomUnit, String roomNameSnapshot, LocalDate checkIn, LocalDate checkOut,
                   int guestCount, String guestName, String guestEmail, String guestPhone,
                   BigDecimal pricePerNightSnapshot, BigDecimal totalAmount, PaymentMethod paymentMethod,
                   Instant holdExpiresAt, Instant consentAt, String clientRequestKey, String requestFingerprint,
                   String statusAccessTokenHash) {
        this.reference = reference;
        this.roomUnit = roomUnit;
        this.roomNameSnapshot = roomNameSnapshot;
        this.checkIn = checkIn;
        this.checkOut = checkOut;
        this.guestCount = guestCount;
        this.guestName = guestName;
        this.guestEmail = guestEmail;
        this.guestPhone = guestPhone;
        this.pricePerNightSnapshot = pricePerNightSnapshot;
        this.totalAmount = totalAmount;
        this.paymentMethod = paymentMethod;
        this.holdExpiresAt = holdExpiresAt;
        this.privacyConsentAt = consentAt;
        this.termsAcceptedAt = consentAt;
        this.clientRequestKey = clientRequestKey;
        this.requestFingerprint = requestFingerprint;
        this.statusAccessTokenHash = statusAccessTokenHash;
    }

    public void expire() { this.status = BookingStatus.EXPIRED; this.updatedAt = Instant.now(); }
    public void confirm() { this.status = BookingStatus.CONFIRMED; this.updatedAt = Instant.now(); }
    public void extendHold(Instant expiry) { this.holdExpiresAt = expiry; this.updatedAt = Instant.now(); }
    public void attachCustomer(UUID userId) { this.customerUserId = userId; this.updatedAt = Instant.now(); }
    public void cancel(String actor, String reason) { this.status = BookingStatus.CANCELLED; this.cancelledBy = actor; this.cancellationReason = reason; this.cancelledAt = Instant.now(); this.updatedAt = this.cancelledAt; }
    public void reschedule(LocalDate checkIn, LocalDate checkOut, BigDecimal total) { this.checkIn=checkIn; this.checkOut=checkOut; this.totalAmount=total; this.status=BookingStatus.RESCHEDULED; this.updatedAt=Instant.now(); }
    public void shortenStay(LocalDate checkOut) { this.checkOut=checkOut; this.status=BookingStatus.RESCHEDULED; this.updatedAt=Instant.now(); }
    public UUID getId() { return id; }
    public String getReference() { return reference; }
    public RoomUnit getRoomUnit() { return roomUnit; }
    public String getRoomNameSnapshot() { return roomNameSnapshot; }
    public LocalDate getCheckIn() { return checkIn; }
    public LocalDate getCheckOut() { return checkOut; }
    public int getGuestCount() { return guestCount; }
    public String getGuestName() { return guestName; }
    public String getGuestEmail() { return guestEmail; }
    public String getGuestPhone() { return guestPhone; }
    public BigDecimal getPricePerNightSnapshot() { return pricePerNightSnapshot; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public BookingStatus getStatus() { return status; }
    public PaymentMethod getPaymentMethod() { return paymentMethod; }
    public Instant getHoldExpiresAt() { return holdExpiresAt; }
    public String getClientRequestKey() { return clientRequestKey; }
    public String getRequestFingerprint() { return requestFingerprint; }
    public String getStatusAccessTokenHash() { return statusAccessTokenHash; }
    public UUID getCustomerUserId() { return customerUserId; }
    public String getCancelledBy() { return cancelledBy; }
    public String getCancellationReason() { return cancellationReason; }
    public Instant getCancelledAt() { return cancelledAt; }
}

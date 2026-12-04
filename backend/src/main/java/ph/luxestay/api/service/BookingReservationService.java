package ph.luxestay.api.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.luxestay.api.dto.BookingCreateRequest;
import ph.luxestay.api.model.*;
import ph.luxestay.api.repository.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.*;
import java.util.*;

@Service
public class BookingReservationService {
    private static final List<BookingStatus> INVENTORY_HOLDING_STATES = List.of(BookingStatus.PENDING, BookingStatus.CONFIRMED, BookingStatus.RESCHEDULED);
    private final RoomRepository rooms;
    private final RoomUnitRepository units;
    private final BlockedDateRepository blocks;
    private final BookingRepository bookings;
    private final BookingPaymentRepository payments;
    private final BookingStatusTokenService tokens;
    private final BookingNotificationService notifications;
    private final PaymentAuditLog paymentAudit;
    private final JdbcTemplate jdbc;
    private final int holdMinutes;

    public BookingReservationService(RoomRepository rooms, RoomUnitRepository units, BlockedDateRepository blocks,
                                    BookingRepository bookings, BookingPaymentRepository payments,
                                    BookingStatusTokenService tokens,
                                    BookingNotificationService notifications,
                                    PaymentAuditLog paymentAudit,
                                    JdbcTemplate jdbc,
                                    @Value("${app.booking.hold-minutes}") int holdMinutes) {
        this.rooms = rooms; this.units = units; this.blocks = blocks; this.bookings = bookings;
        this.payments = payments; this.tokens = tokens; this.notifications=notifications; this.paymentAudit=paymentAudit; this.jdbc=jdbc; this.holdMinutes = holdMinutes;
    }

    @Transactional
    public Reservation reserve(BookingCreateRequest request, String idempotencyKey, UUID requestedCustomerId) {
        if (!request.privacyAccepted() || !request.termsAccepted())
            throw new IllegalArgumentException("Accept the privacy notice and booking terms to continue.");
        if (requestedCustomerId != null) {
            List<Boolean> enabledAccount = jdbc.query("select enabled from app_user where id=? for key share",
                    (rs, row) -> rs.getBoolean(1), requestedCustomerId);
            if (enabledAccount.isEmpty() || !enabledAccount.get(0))
                throw new ConflictException("ACCOUNT_UNAVAILABLE", "Sign in again before creating a reservation.");
        }
        String fingerprint = fingerprint(request);
        Optional<Booking> prior = bookings.findByClientRequestKey(idempotencyKey);
        if (prior.isPresent()) {
            Booking existing = prior.get();
            if (!existing.getRequestFingerprint().equals(fingerprint))
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "This request key was already used for different booking details.");
            return new Reservation(existing, payments.findByBooking_Id(existing.getId()).orElseThrow(), tokens.issue(idempotencyKey), false);
        }

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Manila"));
        if (request.checkIn().isBefore(today)) throw new IllegalArgumentException("Check-in must be today or a future date in Cebu time.");
        if (!request.checkOut().isAfter(request.checkIn())) throw new IllegalArgumentException("Check-out must be after check-in.");
        long nights = Duration.between(request.checkIn().atStartOfDay(), request.checkOut().atStartOfDay()).toDays();
        if (nights > 30) throw new IllegalArgumentException("A booking can be at most 30 nights in this release.");

        Room room = rooms.findBySlugAndActiveTrue(request.roomSlug())
                .orElseThrow(() -> new NotFoundException("ROOM_NOT_FOUND", "Room was not found."));
        if (request.guests() > room.getMaxGuests()) throw new IllegalArgumentException("Guest count exceeds this room's capacity.");

        List<RoomUnit> candidates = units.lockActiveUnitsForRoom(room.getId());
        // A concurrent retry with the same key may have committed while this request waited for the inventory lock.
        Optional<Booking> committedRetry = bookings.findByClientRequestKey(idempotencyKey);
        if (committedRetry.isPresent()) {
            Booking existing = committedRetry.get();
            if (!existing.getRequestFingerprint().equals(fingerprint))
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "This request key was already used for different booking details.");
            return new Reservation(existing, payments.findByBooking_Id(existing.getId()).orElseThrow(), tokens.issue(idempotencyKey), false);
        }
        RoomUnit available = candidates.stream().filter(unit ->
                !blocks.existsByRoomUnit_IdAndStartDateLessThanAndEndDateGreaterThan(unit.getId(), request.checkOut(), request.checkIn())
                        && !bookings.hasOverlappingBooking(unit.getId(), INVENTORY_HOLDING_STATES, request.checkIn(), request.checkOut())
                        && !bookings.hasPendingRescheduleForUnit(unit.getId(), request.checkIn(), request.checkOut())
        ).findFirst().orElseThrow(() -> new ConflictException("ROOM_UNAVAILABLE", "Those dates are no longer available. Choose another date range."));

        BigDecimal nightly = room.getPricePerNight().setScale(2, RoundingMode.UNNECESSARY);
        BigDecimal total = nightly.multiply(BigDecimal.valueOf(nights)).setScale(2, RoundingMode.UNNECESSARY);
        if (request.expectedTotal().setScale(2, RoundingMode.UNNECESSARY).compareTo(total) != 0)
            throw new ConflictException("PRICE_CHANGED", "The rate changed. Review the updated quote before booking.");
        Instant now = Instant.now();
        int effectiveHoldMinutes=request.paymentMethod()==PaymentMethod.CASH
                ? jdbc.queryForObject("select cash_hold_minutes from operational_policy where id=1",Integer.class)
                : holdMinutes;
        Instant expiresAt = now.plus(Duration.ofMinutes(effectiveHoldMinutes));
        String statusToken = tokens.issue(idempotencyKey);
        String reference = "LXS-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
        Booking booking = new Booking(reference, available, room.getName(), request.checkIn(), request.checkOut(),
                request.guests(), request.guestName().trim(), request.guestEmail().trim().toLowerCase(Locale.ROOT), request.guestPhone().trim(),
                nightly, total, request.paymentMethod(), expiresAt, now, idempotencyKey, fingerprint, tokens.hash(statusToken));
        if (requestedCustomerId != null && jdbc.queryForObject("select count(*) from app_user where id=? and lower(email)=lower(?) and email_verified_at is not null", Integer.class, requestedCustomerId, request.guestEmail().trim()) > 0)
            booking.attachCustomer(requestedCustomerId);
        try {
            bookings.saveAndFlush(booking);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("ROOM_UNAVAILABLE", "Those dates were just reserved. Choose another date range.");
        }
        String provider = request.paymentMethod().isOnline() ? "PAYMONGO" : "CASH";
        BookingPayment payment = payments.saveAndFlush(new BookingPayment(booking, provider, total));
        paymentAudit.record(booking.getId(), payment.getId(), "PAYMENT_INITIALIZED", "SYSTEM", null, null, total,
                request.paymentMethod().name().toLowerCase(Locale.ROOT));
        return new Reservation(booking, payment, statusToken, true);
    }

    @Transactional
    public void attachCheckout(UUID bookingId, PayMongoGateway.CheckoutSession session) {
        BookingPayment payment = payments.findByBooking_Id(bookingId).orElseThrow();
        if (payment.getStatus() == PaymentStatus.PENDING) {
            payment.setCheckoutSession(session.id(), session.url());
            paymentAudit.record(payment.getBooking().getId(), payment.getId(), "CHECKOUT_SESSION_CREATED", "PAYMONGO",
                    null, session.id(), payment.getAmount(), null);
        }
    }

    @Transactional(readOnly = true)
    public Reservation get(UUID bookingId) {
        Booking booking = bookings.findById(bookingId).orElseThrow();
        return new Reservation(booking, payments.findByBooking_Id(bookingId).orElseThrow(),
                tokens.issue(booking.getClientRequestKey()), false);
    }

    @Transactional(readOnly = true)
    public List<Reservation> findDue() {
        return bookings.findTop100ByStatusAndHoldExpiresAtLessThanOrderByHoldExpiresAtAsc(BookingStatus.PENDING, Instant.now())
                .stream().map(booking -> new Reservation(booking, payments.findByBooking_Id(booking.getId()).orElseThrow(),
                        tokens.issue(booking.getClientRequestKey()), false)).toList();
    }

    @Transactional
    public void expireIfPending(UUID bookingId) {
        Booking booking = bookings.lockById(bookingId).orElse(null);
        if (booking == null || booking.getStatus() != BookingStatus.PENDING || booking.getHoldExpiresAt().isAfter(Instant.now())) return;
        BookingPayment payment = payments.findByBooking_Id(bookingId).orElseThrow();
        if (payment.getStatus() != PaymentStatus.PENDING) return;
        payment.markFailed();
        booking.expire();
        paymentAudit.record(booking.getId(), payment.getId(), "PAYMENT_HOLD_EXPIRED", "SYSTEM", null,
                payment.getProviderCheckoutSessionId(), payment.getAmount(), null);
        notifications.enqueueCashHoldExpired(booking);
    }

    @Transactional
    public void extendPendingHold(UUID bookingId, int minutes) {
        Booking booking = bookings.lockById(bookingId).orElse(null);
        if (booking != null && booking.getStatus() == BookingStatus.PENDING)
            booking.extendHold(Instant.now().plus(Duration.ofMinutes(minutes)));
    }

    @Transactional(readOnly = true)
    public BookingStatusViewData status(String reference, String rawToken) {
        Booking booking = bookings.findByReferenceAndStatusAccessTokenHash(reference, tokens.hash(rawToken))
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking could not be found."));
        BookingPayment payment = payments.findByBooking_Id(booking.getId()).orElseThrow();
        return new BookingStatusViewData(booking, payment);
    }

    private static String fingerprint(BookingCreateRequest request) {
        String canonical = String.join("\n", request.roomSlug(), request.checkIn().toString(), request.checkOut().toString(),
                Integer.toString(request.guests()), request.guestName().trim(), request.guestEmail().trim().toLowerCase(Locale.ROOT),
                request.guestPhone().trim(), request.expectedTotal().setScale(2, RoundingMode.UNNECESSARY).toPlainString(), request.paymentMethod().name(),
                Boolean.toString(request.privacyAccepted()), Boolean.toString(request.termsAccepted()));
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public record Reservation(Booking booking, BookingPayment payment, String statusToken, boolean newlyCreated) {}
    public record BookingStatusViewData(Booking booking, BookingPayment payment) {}
}

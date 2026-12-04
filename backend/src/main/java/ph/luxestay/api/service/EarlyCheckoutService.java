package ph.luxestay.api.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.luxestay.api.model.*;
import ph.luxestay.api.repository.BookingPaymentRepository;
import ph.luxestay.api.repository.BookingRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class EarlyCheckoutService {
    private static final ZoneId HOTEL_ZONE = ZoneId.of("Asia/Manila");
    private final BookingRepository bookings;
    private final BookingPaymentRepository payments;
    private final JdbcTemplate jdbc;
    private final BookingNotificationService notifications;
    private final AccessCredentialService credentials;
    private final PaymentAuditLog paymentAudit;

    public EarlyCheckoutService(BookingRepository bookings, BookingPaymentRepository payments, JdbcTemplate jdbc,
                                BookingNotificationService notifications, AccessCredentialService credentials,
                                PaymentAuditLog paymentAudit) {
        this.bookings = bookings;
        this.payments = payments;
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.credentials = credentials;
        this.paymentAudit = paymentAudit;
    }

    @Transactional(readOnly = true)
    public Preview preview(String reference, UUID customerId, LocalDate newCheckOut) {
        Booking booking = bookings.findByReferenceAndCustomerUserId(reference, customerId)
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking could not be found."));
        return calculate(booking, newCheckOut);
    }

    @Transactional
    public Result shorten(String reference, UUID customerId, LocalDate newCheckOut) {
        Booking booking = bookings.lockByReferenceAndCustomer(reference, customerId)
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking could not be found."));
        Preview preview = calculate(booking, newCheckOut);
        BookingPayment payment = payments.findByBooking_Id(booking.getId()).orElseThrow();
        LocalDate oldCheckOut = booking.getCheckOut();
        BigDecimal previousTotal = booking.getTotalAmount();

        booking.shortenStay(newCheckOut);
        BigDecimal revisedTotal = previousTotal.subtract(preview.refundAmount()).max(BigDecimal.ZERO)
                .setScale(2, RoundingMode.DOWN);
        UUID historyId = UUID.randomUUID();
        jdbc.update("""
                insert into early_checkout_history
                (id,booking_id,actor_user_id,previous_check_out,new_check_out,unused_nights,previous_total,revised_total,refund_amount)
                values (?,?,?,?,?,?,?,?,?)
                """, historyId, booking.getId(), customerId, oldCheckOut, newCheckOut, preview.unusedNights(),
                previousTotal, revisedTotal, preview.refundAmount());
        if (preview.refundAmount().signum() > 0) {
            UUID paymentId = jdbc.queryForObject("select id from booking_payment where booking_id=?", UUID.class, booking.getId());
            jdbc.update("""
                    insert into refund(id,booking_id,payment_id,amount,reason,idempotency_key)
                    values(?,?,?,?,?,?)
                    """, UUID.randomUUID(), booking.getId(), paymentId, preview.refundAmount(),
                    "Early checkout unused-night refund", "early-checkout-" + historyId);
            payment.markRefundPending(payment.getProviderPaymentId());
            paymentAudit.record(booking.getId(), payment.getId(), "REFUND_REQUESTED", "CUSTOMER",
                    null, payment.getProviderPaymentId(), preview.refundAmount(), "early_checkout");
        }
        credentials.shortenStay(booking);
        notifications.enqueueReschedule(booking);
        return new Result(booking.getReference(), oldCheckOut, newCheckOut, preview.unusedNights(),
                preview.refundAmount(), revisedTotal, preview.refundPercent(),
                preview.refundAmount().signum() > 0
                        ? "Your stay was shortened. The policy refund is being returned to the original payment method."
                        : "Your stay was shortened. The current policy does not refund unused nights.");
    }

    private Preview calculate(Booking booking, LocalDate newCheckOut) {
        LocalDate today = LocalDate.now(HOTEL_ZONE);
        if (booking.getStatus() != BookingStatus.CONFIRMED && booking.getStatus() != BookingStatus.RESCHEDULED)
            throw new ConflictException("BOOKING_NOT_SHORTENABLE", "Only confirmed bookings can be shortened.");
        BookingPayment payment = payments.findByBooking_Id(booking.getId()).orElseThrow();
        if (payment.getStatus() != PaymentStatus.PAID && payment.getStatus() != PaymentStatus.PARTIALLY_REFUNDED)
            throw new ConflictException("PAYMENT_NOT_SETTLED", "The reservation must be fully paid before shortening the stay.");
        if (booking.getCheckIn().isAfter(today))
            throw new ConflictException("STAY_NOT_STARTED", "Use Change dates to adjust a stay before check-in.");
        if (newCheckOut == null || newCheckOut.isBefore(today) || !newCheckOut.isAfter(booking.getCheckIn())
                || !newCheckOut.isBefore(booking.getCheckOut()))
            throw new IllegalArgumentException("Choose a checkout date from today up to, but not including, the current checkout.");

        int unusedNights = Math.toIntExact(ChronoUnit.DAYS.between(newCheckOut, booking.getCheckOut()));
        BigDecimal refundPercent = jdbc.queryForObject(
                "select early_checkout_refund_percent from operational_policy where id=1", BigDecimal.class);
        BigDecimal requested = booking.getPricePerNightSnapshot().multiply(BigDecimal.valueOf(unusedNights))
                .multiply(refundPercent).divide(new BigDecimal("100"), 2, RoundingMode.DOWN);
        BigDecimal remaining = jdbc.queryForObject("""
                select greatest(p.amount-coalesce(sum(r.amount) filter (where r.status in ('PENDING','PROCESSING','SUCCEEDED')),0),0)
                from booking_payment p left join refund r on r.payment_id=p.id
                where p.booking_id=? group by p.id,p.amount
                """, BigDecimal.class, booking.getId());
        BigDecimal refund = requested.min(remaining).setScale(2, RoundingMode.DOWN);
        return new Preview(booking.getReference(), booking.getCheckOut(), newCheckOut, unusedNights,
                refund, refundPercent, remaining.subtract(refund).max(BigDecimal.ZERO).setScale(2, RoundingMode.DOWN));
    }

    public record Preview(String reference, LocalDate currentCheckOut, LocalDate newCheckOut, int unusedNights,
                          BigDecimal refundAmount, BigDecimal refundPercent, BigDecimal nonRefundedPaidAmount) {}
    public record Result(String reference, LocalDate previousCheckOut, LocalDate newCheckOut, int unusedNights,
                         BigDecimal refundAmount, BigDecimal revisedPaidAmount, BigDecimal refundPercent, String message) {}
}

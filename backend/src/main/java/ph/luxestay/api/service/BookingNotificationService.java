package ph.luxestay.api.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.luxestay.api.model.Booking;
import ph.luxestay.api.model.PaymentMethod;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Durable, idempotent notification outbox. Message bodies are rendered only at send time. */
@Service
public class BookingNotificationService {
    private final JdbcTemplate jdbc;
    private final boolean accessEnabled;
    public BookingNotificationService(JdbcTemplate jdbc,@Value("${app.access.enabled:false}") boolean accessEnabled) { this.jdbc = jdbc;this.accessEnabled=accessEnabled; }

    @Transactional
    public void enqueueBookingReceived(Booking booking) {
        enqueue(booking,"EMAIL","BOOKING_RECEIVED",booking.getGuestEmail());
        enqueue(booking,"SMS","BOOKING_RECEIVED",booking.getGuestPhone());
        enqueueInApp(booking,"BOOKING_RECEIVED","Booking received",
                "We received booking " + booking.getReference() + ". Payment is not confirmed until the hotel or payment provider confirms it.");
        if (booking.getPaymentMethod() == PaymentMethod.CASH) {
            Instant reminder = booking.getHoldExpiresAt().minus(Duration.ofMinutes(30));
            if (reminder.isBefore(Instant.now())) reminder = Instant.now();
            enqueueAt(booking,"EMAIL","CASH_BOOKING_REMINDER",booking.getGuestEmail(),reminder);
            enqueueAt(booking,"SMS","CASH_BOOKING_REMINDER",booking.getGuestPhone(),reminder);
            enqueueInApp(booking,"CASH_BOOKING_REMINDER","Cash payment due",
                    "Please pay for booking " + booking.getReference() + " at the hotel before " + booking.getHoldExpiresAt() + ".");
        }
    }

    @Transactional
    public void enqueueCashHoldExpired(Booking booking) {
        if (booking.getPaymentMethod() != PaymentMethod.CASH) return;
        enqueue(booking,"EMAIL","CASH_HOLD_EXPIRED",booking.getGuestEmail());
        enqueue(booking,"SMS","CASH_HOLD_EXPIRED",booking.getGuestPhone());
        enqueueInApp(booking,"CASH_HOLD_EXPIRED","Cash hold expired",
                "The hold for booking " + booking.getReference() + " expired and its dates were released. Start a new booking to try again.");
    }

    @Transactional
    public void enqueueConfirmation(Booking booking) {
        enqueue(booking, "EMAIL", "BOOKING_CONFIRMED", booking.getGuestEmail());
        enqueue(booking, "SMS", "BOOKING_CONFIRMED", booking.getGuestPhone());
        String roomNumber = booking.getRoomUnit() == null ? null : booking.getRoomUnit().getRoomNumber();
        String roomText = roomNumber == null || roomNumber.isBlank() ? "Open My bookings for your stay details." : "Your room number is " + roomNumber + ".";
        enqueueInApp(booking, "BOOKING_CONFIRMED", "Reservation confirmed",
                "Booking " + booking.getReference() + " is confirmed. " + roomText);
    }

    @Transactional
    public void enqueueCancellation(Booking booking) {
        boolean hotelCancelled = "ADMIN".equals(booking.getCancelledBy());
        String template = hotelCancelled ? "HOTEL_CANCELLED" : "CANCELLATION_CONFIRMED";
        String title = hotelCancelled ? "Hotel cancelled your stay" : "Reservation cancelled";
        enqueue(booking,"EMAIL",template,booking.getGuestEmail());
        enqueue(booking,"SMS",template,booking.getGuestPhone());
        enqueueInApp(booking,template,title,
                "Booking " + booking.getReference() + " was cancelled. Check My bookings for refund status.");
    }

    @Transactional
    public void enqueueRefund(Booking booking) {
        enqueue(booking,"EMAIL","REFUND_PROCESSED",booking.getGuestEmail());
        enqueue(booking,"SMS","REFUND_PROCESSED",booking.getGuestPhone());
        enqueueInApp(booking,"REFUND_PROCESSED","Refund processed",
                "A refund update is available for booking " + booking.getReference() + ".");
    }

    @Transactional
    public void enqueueReschedule(Booking booking) {
        enqueue(booking,"EMAIL","BOOKING_RESCHEDULED",booking.getGuestEmail());
        enqueue(booking,"SMS","BOOKING_RESCHEDULED",booking.getGuestPhone());
        enqueueInApp(booking,"BOOKING_RESCHEDULED","Stay dates updated",
                "Booking " + booking.getReference() + " now ends " + booking.getCheckOut() + ". Open My bookings for the full details.");
    }

    @Transactional
    public void releaseDueAccessCodes() {
        if(!accessEnabled)return;
        var due = jdbc.query("select c.booking_id from access_credential c join booking b on b.id=c.booking_id join booking_payment p on p.booking_id=b.id where c.released_at is null and c.provisioned_at is not null and c.revoked_at is null and c.release_at <= now() and c.expires_at > now() and b.status in ('CONFIRMED','RESCHEDULED') and p.status in ('PAID','PARTIALLY_REFUNDED') order by c.release_at limit 50 for update of c skip locked",
                (rs, n) -> rs.getObject(1, UUID.class));
        for (UUID id : due) {
            jdbc.update("update access_credential set released_at=now() where booking_id=? and released_at is null", id);
            enqueueById(id, "EMAIL", "ACCESS_CODE", "guest_email");
            enqueueById(id, "SMS", "ACCESS_CODE", "guest_phone");
            enqueueAccessCodeInApp(id);
        }
    }

    private void enqueue(Booking b, String channel, String template, String recipient) {
        jdbc.update("insert into notification(id,booking_id,channel,template,recipient) values (?,?,?,?,?) on conflict (booking_id,channel,template) do nothing",
                UUID.randomUUID(), b.getId(), channel, template, recipient);
    }
    private void enqueueAt(Booking b,String channel,String template,String recipient,Instant dueAt) {
        jdbc.update("insert into notification(id,booking_id,channel,template,recipient,next_attempt_at) values(?,?,?,?,?,?) on conflict (booking_id,channel,template) do nothing",
                UUID.randomUUID(),b.getId(),channel,template,recipient,dueAt);
    }
    private void enqueueById(UUID id, String channel, String template, String column) {
        jdbc.update("insert into notification(id,booking_id,channel,template,recipient) select ?,id,?,?," + column + " from booking where id=? on conflict (booking_id,channel,template) do nothing",
                UUID.randomUUID(), channel, template, id);
    }
    private void enqueueAccessCodeInApp(UUID bookingId) {
        jdbc.update("insert into customer_notification(user_id,booking_id,template,title,message) select customer_user_id,id,'ACCESS_CODE','Access details ready','Your room access code is available in My bookings. It is not included in this notification.' from booking where id=? and customer_user_id is not null", bookingId);
    }
    private void enqueueInApp(Booking booking, String template, String title, String message) {
        UUID userId = booking.getCustomerUserId();
        if (userId == null) return;
        jdbc.update("insert into customer_notification(user_id,booking_id,template,title,message) values(?,?,?,?,?)",
                userId, booking.getId(), template, title, message);
    }
}

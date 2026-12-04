package ph.luxestay.api.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component
public class NotificationDeliveryScheduler {
    private final JdbcTemplate jdbc;
    private final JavaMailSender mail;
    private final AccessCredentialService credentials;
    private final BookingNotificationService notifications;
    private final SemaphoreSmsSender sms;
    private final String fromAddress;
    private final boolean accessEnabled;

    public NotificationDeliveryScheduler(JdbcTemplate jdbc, JavaMailSender mail, AccessCredentialService credentials, BookingNotificationService notifications, SemaphoreSmsSender sms,
            @Value("${app.mail.from:no-reply@luxestay.local}") String fromAddress,
            @Value("${app.access.enabled:false}") boolean accessEnabled) {
        this.jdbc=jdbc; this.mail=mail; this.credentials=credentials; this.notifications=notifications; this.sms=sms; this.fromAddress=fromAddress;this.accessEnabled=accessEnabled;
    }

    @Scheduled(fixedDelayString = "${app.notifications.poll-ms:10000}")
    public void deliver() {
        jdbc.update("update notification set delivery_status='PENDING',next_attempt_at=now(),updated_at=now() where delivery_status='PROCESSING' and updated_at < now()-interval '5 minutes'");
        List<UUID> due = jdbc.query("select id from notification where delivery_status='PENDING' and next_attempt_at<=now() order by created_at limit 25", (rs,n)->rs.getObject(1, UUID.class));
        for (UUID id : due) {
            int claimed = jdbc.update("update notification set delivery_status='PROCESSING',attempts=attempts+1,updated_at=now() where id=? and delivery_status='PENDING'", id);
            if (claimed == 1) deliverOne(id);
        }
    }

    @Scheduled(fixedDelayString = "${app.access.poll-ms:60000}")
    public void releaseAccess() { notifications.releaseDueAccessCodes(); }

    private void deliverOne(UUID id) {
        try {
            List<Notice> notices = jdbc.query("select n.channel,n.template,n.recipient,b.reference,b.guest_name,b.room_name_snapshot,b.check_in,b.check_out,ru.room_number,c.encrypted_passcode,b.total_amount as booking_total,coalesce((select sum(r.amount) from refund r where r.booking_id=b.id),0) as refund_amount,b.payment_method,b.hold_expires_at,b.cancelled_by from notification n join booking b on b.id=n.booking_id join room_unit ru on ru.id=b.room_unit_id join booking_payment p on p.booking_id=b.id left join access_credential c on c.booking_id=b.id where n.id=? and ((n.template='BOOKING_RECEIVED' and b.status in ('PENDING','CONFIRMED','RESCHEDULED','CANCELLED')) or (n.template='BOOKING_CONFIRMED' and b.status in ('CONFIRMED','RESCHEDULED')) or (n.template='CANCELLATION_CONFIRMED' and b.status='CANCELLED') or (n.template='HOTEL_CANCELLED' and b.status='CANCELLED' and b.cancelled_by='ADMIN') or (n.template='BOOKING_RESCHEDULED' and b.status='RESCHEDULED') or (n.template='REFUND_PROCESSED' and exists(select 1 from refund r where r.booking_id=b.id and r.status='SUCCEEDED')) or (n.template='ACCESS_CODE' and b.status in ('CONFIRMED','RESCHEDULED') and p.status in ('PAID','PARTIALLY_REFUNDED') and c.provisioned_at is not null and c.released_at is not null and c.revoked_at is null and c.valid_from<=now() and c.expires_at>now()) or (n.template='CASH_BOOKING_REMINDER' and b.payment_method='CASH' and b.status='PENDING' and b.hold_expires_at>now()) or (n.template='CASH_HOLD_EXPIRED' and b.payment_method='CASH' and b.status='EXPIRED'))",
                    (rs,row)->new Notice(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getDate(7).toLocalDate().toString(),rs.getDate(8).toLocalDate().toString(),rs.getString(9),rs.getString(10),rs.getBigDecimal("booking_total"),rs.getBigDecimal("refund_amount"),rs.getString("payment_method"),rs.getTimestamp("hold_expires_at").toInstant().toString(),rs.getString("cancelled_by")), id);
            if (notices.isEmpty()) {
                Boolean waitingForCashExpiry = jdbc.queryForObject("select exists(select 1 from notification n join booking b on b.id=n.booking_id where n.id=? and n.template='CASH_HOLD_EXPIRED' and b.status='PENDING' and b.payment_method='CASH' and b.hold_expires_at<=now())",Boolean.class,id);
                if(Boolean.TRUE.equals(waitingForCashExpiry)){
                    jdbc.update("update notification set delivery_status='PENDING',next_attempt_at=now()+interval '15 seconds',updated_at=now(),last_error_code=null where id=?",id);
                    return;
                }
                jdbc.update("update notification set delivery_status='CANCELLED',updated_at=now(),last_error_code='not_eligible' where id=?", id);
                return;
            }
            Notice n = notices.get(0);
            if("ACCESS_CODE".equals(n.template)&&!accessEnabled){jdbc.update("update notification set delivery_status='CANCELLED',updated_at=now(),last_error_code='access_delivery_disabled' where id=?",id);return;}
            String subject = "LuxeStay booking confirmed — " + n.reference;
            String body = "Hello " + n.guestName + ",\n\nYour booking " + n.reference + " is confirmed.\nRoom: " + n.roomName + " (" + n.roomNumber + ")\nStay: " + n.checkIn + " to " + n.checkOut + "\n\nThank you for choosing LuxeStay.";
            if("BOOKING_RECEIVED".equals(n.template)){
                subject="LuxeStay booking received — " + n.reference;
                body="Hello "+n.guestName+",\n\nWe received booking "+n.reference+" for "+n.checkIn+" to "+n.checkOut+". The reservation is not confirmed until payment is completed or hotel staff confirm cash payment.\n\nYou can follow the status in My bookings.";
            }
            if ("ACCESS_CODE".equals(n.template)) {
                if (n.encryptedCode == null) throw new IllegalStateException("credential_unavailable");
                String code = credentials.decrypt(n.encryptedCode);
                subject = "Your LuxeStay room access details";
                body = "Your room access code is " + code + ". It is valid only during your booked stay. Please keep it private.";
            }
            if ("CANCELLATION_CONFIRMED".equals(n.template)) {
                subject = "LuxeStay cancellation — " + n.reference;
                body = "Hello " + n.guestName + ",\n\nYour booking " + n.reference + " has been cancelled.\n" + (n.refundAmount.signum()>0?"Refund requested: PHP "+n.refundAmount.toPlainString()+" to your original payment method. Gateway processing times apply.":"No refund is due under the cancellation policy.");
            }
            if("HOTEL_CANCELLED".equals(n.template)){
                subject="LuxeStay hotel cancellation — " + n.reference;
                body="Hello "+n.guestName+",\n\nThe hotel cancelled booking "+n.reference+". Any captured payment is being returned to the original payment method. Check My bookings for refund status, or contact support if you need help.";
            }
            if("CASH_BOOKING_REMINDER".equals(n.template)){
                subject="LuxeStay cash payment reminder — " + n.reference;
                body="Hello "+n.guestName+",\n\nYour cash reservation "+n.reference+" is on hold until "+n.holdExpiresAt+". Please pay at the hotel before then. The hold expires automatically if staff have not confirmed payment.";
            }
            if("CASH_HOLD_EXPIRED".equals(n.template)){
                subject="LuxeStay reservation hold expired — " + n.reference;
                body="Hello "+n.guestName+",\n\nThe cash hold for booking "+n.reference+" expired and the dates were released. Please start a new booking if you still need a room.";
            }
            if ("REFUND_PROCESSED".equals(n.template)) {
                subject="LuxeStay refund processed — " + n.reference;
                body="Hello "+n.guestName+",\n\nA refund of PHP "+n.refundAmount.toPlainString()+" for booking "+n.reference+" has been processed to the original payment method. Your payment provider may take time to post it.";
            }
            if ("BOOKING_RESCHEDULED".equals(n.template)) {
                subject="LuxeStay dates updated — " + n.reference;
                body="Hello "+n.guestName+",\n\nYour booking "+n.reference+" is now scheduled for "+n.checkIn+" to "+n.checkOut+". Updated room total: PHP "+n.bookingTotal.toPlainString()+".";
            }
            if ("EMAIL".equals(n.channel)) {
                SimpleMailMessage message = new SimpleMailMessage(); message.setFrom(fromAddress); message.setTo(n.recipient); message.setSubject(subject); message.setText(body); mail.send(message);
            } else sms.send(n.recipient, List.of("ACCESS_CODE","CANCELLATION_CONFIRMED","HOTEL_CANCELLED","REFUND_PROCESSED","BOOKING_RESCHEDULED","BOOKING_RECEIVED","CASH_BOOKING_REMINDER","CASH_HOLD_EXPIRED").contains(n.template) ? body : "LuxeStay " + n.reference + " confirmed. " + n.roomName + " room " + n.roomNumber + ", " + n.checkIn + " to " + n.checkOut + ".");
            jdbc.update("update notification set delivery_status='SENT',sent_at=now(),updated_at=now(),last_error_code=null where id=?", id);
        } catch (Exception ex) {
            int attempts = jdbc.queryForObject("select attempts from notification where id=?", Integer.class, id);
            long seconds = Math.min(21600L, 30L * (1L << Math.min(10, Math.max(0, attempts - 1))));
            jdbc.update("update notification set delivery_status='PENDING',next_attempt_at=now()+(? * interval '1 second'),updated_at=now(),last_error_code=? where id=?", seconds, ex.getClass().getSimpleName().substring(0, Math.min(64, ex.getClass().getSimpleName().length())), id);
        }
    }

    private record Notice(String channel,String template,String recipient,String reference,String guestName,String roomName,String checkIn,String checkOut,String roomNumber,String encryptedCode,java.math.BigDecimal bookingTotal,java.math.BigDecimal refundAmount,String paymentMethod,String holdExpiresAt,String cancelledBy) {}
}

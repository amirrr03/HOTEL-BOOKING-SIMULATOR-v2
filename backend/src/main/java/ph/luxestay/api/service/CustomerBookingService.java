package ph.luxestay.api.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
public class CustomerBookingService {
    private final JdbcTemplate jdbc;
    private final AccessCredentialService credentials;
    public CustomerBookingService(JdbcTemplate jdbc,AccessCredentialService credentials){this.jdbc=jdbc;this.credentials=credentials;}

    @Transactional
    public int claimBookings(UUID userId) {
        Integer verified=jdbc.queryForObject("select count(*) from app_user where id=? and enabled=true and email_verified_at is not null",Integer.class,userId);
        if(verified==null || verified==0) throw new AuthService.AuthException(403,"Verify your email before linking reservations.");
        int claimed=jdbc.update("update booking b set customer_user_id=? where b.customer_user_id is null and lower(b.guest_email)=(select lower(u.email) from app_user u where u.id=? and u.email_verified_at is not null)",userId,userId);
        if(claimed>0)jdbc.update("""
                insert into customer_notification(user_id,booking_id,template,title,message)
                select b.customer_user_id,b.id,'BOOKING_CONFIRMED','Reservation confirmed',
                    'Booking '||b.reference||' is confirmed. Your room number is '||ru.room_number||'.'
                from booking b join booking_payment p on p.booking_id=b.id join room_unit ru on ru.id=b.room_unit_id
                where b.customer_user_id=? and b.status in ('CONFIRMED','RESCHEDULED')
                  and p.status in ('PAID','PARTIALLY_REFUNDED','REFUND_PENDING')
                  and not exists(select 1 from customer_notification n where n.booking_id=b.id and n.user_id=b.customer_user_id and n.template='BOOKING_CONFIRMED')
                """,userId);
        return claimed;
    }

    @Transactional(readOnly=true)
    public List<CustomerBooking> list(UUID userId) {
        var rows=jdbc.query("select b.id,b.reference,b.status,b.payment_method,p.status as payment_status,b.room_name_snapshot,b.check_in,b.check_out,b.total_amount,ru.room_number,c.encrypted_passcode,c.released_at,c.valid_from,c.expires_at,c.revoked_at,coalesce((select sum(r.amount) from refund r where r.booking_id=b.id and r.status='SUCCEEDED'),0) as refunded_amount,ra.checkout_url as reschedule_checkout_url,ra.proposed_check_in,ra.proposed_check_out,ra.amount_due from booking b join booking_payment p on p.booking_id=b.id join room_unit ru on ru.id=b.room_unit_id left join access_credential c on c.booking_id=b.id left join lateral(select a.checkout_url,a.proposed_check_in,a.proposed_check_out,a.amount_due from reschedule_adjustment a where a.booking_id=b.id and a.status='PENDING' order by a.created_at desc limit 1) ra on true where b.customer_user_id=? order by b.check_in desc,b.created_at desc",(rs,n)->new Row(rs.getObject("id",UUID.class),rs.getString("reference"),rs.getString("status"),rs.getString("payment_method"),rs.getString("payment_status"),rs.getString("room_name_snapshot"),rs.getObject("check_in",LocalDate.class),rs.getObject("check_out",LocalDate.class),rs.getBigDecimal("total_amount"),rs.getString("room_number"),rs.getString("encrypted_passcode"),rs.getTimestamp("released_at")==null?null:rs.getTimestamp("released_at").toInstant(),rs.getTimestamp("valid_from")==null?null:rs.getTimestamp("valid_from").toInstant(),rs.getTimestamp("expires_at")==null?null:rs.getTimestamp("expires_at").toInstant(),rs.getTimestamp("revoked_at")==null?null:rs.getTimestamp("revoked_at").toInstant(),rs.getBigDecimal("refunded_amount"),rs.getString("reschedule_checkout_url"),rs.getObject("proposed_check_in",LocalDate.class),rs.getObject("proposed_check_out",LocalDate.class),rs.getBigDecimal("amount_due")),userId);
        Instant now=Instant.now();
        return rows.stream().map(row->{
            boolean paid=row.paymentStatus.equals("PAID")||row.paymentStatus.equals("PARTIALLY_REFUNDED")||row.paymentStatus.equals("REFUND_PENDING");
            boolean confirmed=row.status.equals("CONFIRMED")||row.status.equals("RESCHEDULED");
            String roomNumber=paid&&confirmed?row.roomNumber:null;
            String accessCode=null;
            if(paid&&confirmed&&row.encryptedCode!=null&&row.releasedAt!=null&&row.revokedAt==null&&row.validFrom!=null&&row.expiresAt!=null&&!now.isBefore(row.validFrom)&&now.isBefore(row.expiresAt))
                accessCode=credentials.decrypt(row.encryptedCode);
            return new CustomerBooking(row.reference,row.status,row.paymentMethod,row.paymentStatus,row.roomName,row.checkIn,row.checkOut,row.total,roomNumber,accessCode,row.refundedAmount,row.rescheduleCheckoutUrl,row.proposedCheckIn,row.proposedCheckOut,row.amountDue);
        }).toList();
    }

    private record Row(UUID id,String reference,String status,String paymentMethod,String paymentStatus,String roomName,LocalDate checkIn,LocalDate checkOut,BigDecimal total,String roomNumber,String encryptedCode,Instant releasedAt,Instant validFrom,Instant expiresAt,Instant revokedAt,BigDecimal refundedAmount,String rescheduleCheckoutUrl,LocalDate proposedCheckIn,LocalDate proposedCheckOut,BigDecimal amountDue){}
    public record CustomerBooking(String reference,String bookingStatus,String paymentMethod,String paymentStatus,String roomName,LocalDate checkIn,LocalDate checkOut,BigDecimal totalAmount,String roomNumber,String accessCode,BigDecimal refundedAmount,String rescheduleCheckoutUrl,LocalDate proposedCheckIn,LocalDate proposedCheckOut,BigDecimal amountDue){}
}

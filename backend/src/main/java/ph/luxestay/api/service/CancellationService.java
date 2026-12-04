package ph.luxestay.api.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.luxestay.api.model.*;
import ph.luxestay.api.repository.BookingPaymentRepository;
import ph.luxestay.api.repository.BookingRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class CancellationService {
    private static final ZoneId HOTEL_ZONE=ZoneId.of("Asia/Manila");
    private final BookingRepository bookings;
    private final BookingPaymentRepository payments;
    private final JdbcTemplate jdbc;
    private final PayMongoGateway gateway;
    private final BookingNotificationService notifications;
    private final PhysicalLockActionService physicalLockActions;
    private final PaymentAuditLog paymentAudit;
    public CancellationService(BookingRepository bookings,BookingPaymentRepository payments,JdbcTemplate jdbc,PayMongoGateway gateway,BookingNotificationService notifications,PhysicalLockActionService physicalLockActions,PaymentAuditLog paymentAudit){this.bookings=bookings;this.payments=payments;this.jdbc=jdbc;this.gateway=gateway;this.notifications=notifications;this.physicalLockActions=physicalLockActions;this.paymentAudit=paymentAudit;}

    @Transactional(readOnly=true)
    public CancellationPreview preview(String reference,UUID customerId){
        Booking b=bookings.findByReferenceAndCustomerUserId(reference,customerId).orElseThrow(()->new NotFoundException("BOOKING_NOT_FOUND","Booking could not be found."));
        BookingPayment p=payments.findByBooking_Id(b.getId()).orElseThrow();
        BigDecimal refund=calculateRefund(b,p);
        return new CancellationPreview(b.getReference(),refund,p.getAmount().subtract(refund).max(BigDecimal.ZERO).setScale(2,RoundingMode.HALF_UP),refund.signum()>0?"Refund follows the hotel's cancellation policy and returns to the original payment method.":"No refund is due under the current cancellation policy.");
    }

    @Transactional
    public CancellationResult cancel(String reference,UUID customerId,String reason){
        Booking b=bookings.lockByReferenceAndCustomer(reference,customerId).orElseThrow(()->new NotFoundException("BOOKING_NOT_FOUND","Booking could not be found."));
        if(b.getStatus()==BookingStatus.CANCELLED){BigDecimal prior=jdbc.queryForObject("select coalesce(sum(amount),0) from refund where booking_id=? and status<>'FAILED'",BigDecimal.class,b.getId());return new CancellationResult(b.getReference(),b.getStatus().name(),prior,"Cancellation was already recorded.");}
        if(b.getStatus()!=BookingStatus.PENDING&&b.getStatus()!=BookingStatus.CONFIRMED&&b.getStatus()!=BookingStatus.RESCHEDULED)
            throw new ConflictException("BOOKING_NOT_CANCELLABLE","This reservation can no longer be cancelled.");
        BookingPayment p=payments.findByBooking_Id(b.getId()).orElseThrow();
        if(p.getStatus()==PaymentStatus.PENDING&&p.getProvider().equals("PAYMONGO")){
            String session=p.getProviderCheckoutSessionId();
            if(session==null)throw new ConflictException("PAYMENT_IN_PROGRESS","The checkout is still being prepared. Try cancellation again shortly.");
            boolean expired=gateway.expireCheckout(session);
            if(!expired&& !"expired".equalsIgnoreCase(gateway.checkoutStatus(session)))
                throw new ConflictException("PAYMENT_IN_PROGRESS","Payment may still be processing. The room remains held until payment status is confirmed.");
            p.markFailed();
            paymentAudit.record(b.getId(),p.getId(),"PENDING_PAYMENT_CANCELLED","CUSTOMER",null,p.getProviderCheckoutSessionId(),BigDecimal.ZERO,null);
        }else if(p.getStatus()==PaymentStatus.PENDING){p.markFailed();paymentAudit.record(b.getId(),p.getId(),"PENDING_PAYMENT_CANCELLED","CUSTOMER",null,null,BigDecimal.ZERO,null);}

        BigDecimal refund=calculateRefund(b,p);
        b.cancel("CUSTOMER",reason==null?null:reason.trim());
        expirePendingReschedules(b.getId());
        physicalLockActions.queueRemoval(b.getId(), "CUSTOMER_CANCELLED");
        jdbc.update("update access_credential set revoked_at=now() where booking_id=? and revoked_at is null",b.getId());
        jdbc.update("update notification set delivery_status='CANCELLED',updated_at=now(),last_error_code='booking_cancelled' where booking_id=? and template='ACCESS_CODE' and delivery_status in ('PENDING','PROCESSING')",b.getId());
        if(refund.signum()>0&&(p.getStatus()==PaymentStatus.PAID||p.getStatus()==PaymentStatus.PARTIALLY_REFUNDED)){
            UUID refundId=UUID.randomUUID();
            jdbc.update("insert into refund(id,booking_id,payment_id,amount,reason,idempotency_key) values(?,?,?,?,?,?)",refundId,b.getId(),jdbc.queryForObject("select id from booking_payment where booking_id=?",UUID.class,b.getId()),refund,"Customer cancellation",refundId.toString());
            p.markRefundPending(p.getProviderPaymentId());
            paymentAudit.record(b.getId(),p.getId(),"REFUND_REQUESTED","CUSTOMER",null,p.getProviderPaymentId(),refund,"customer_cancellation");
        }
        notifications.enqueueCancellation(b);
        return new CancellationResult(b.getReference(),b.getStatus().name(),refund,"Your cancellation is recorded. Any refund will return to the original payment method after gateway processing.");
    }

    @Transactional
    public CancellationResult cancelByHotel(String reference,String reason){
        Booking b=bookings.lockByReference(reference).orElseThrow(()->new NotFoundException("BOOKING_NOT_FOUND","Booking could not be found."));
        if(b.getStatus()==BookingStatus.CANCELLED)return new CancellationResult(b.getReference(),b.getStatus().name(),jdbc.queryForObject("select coalesce(sum(amount),0) from refund where booking_id=? and status<>'FAILED'",BigDecimal.class,b.getId()),"Cancellation was already recorded.");
        if(b.getStatus()!=BookingStatus.PENDING&&b.getStatus()!=BookingStatus.CONFIRMED&&b.getStatus()!=BookingStatus.RESCHEDULED)throw new ConflictException("BOOKING_NOT_CANCELLABLE","This reservation can no longer be cancelled.");
        BookingPayment p=payments.findByBooking_Id(b.getId()).orElseThrow();
        if(p.getStatus()==PaymentStatus.PENDING&&"PAYMONGO".equals(p.getProvider())){
            String session=p.getProviderCheckoutSessionId();if(session==null)throw new ConflictException("PAYMENT_IN_PROGRESS","Checkout is still being prepared.");
            if(!gateway.expireCheckout(session)&&!"expired".equalsIgnoreCase(gateway.checkoutStatus(session)))throw new ConflictException("PAYMENT_IN_PROGRESS","The online payment is unresolved. Keep this reservation active until status is confirmed.");p.markFailed();paymentAudit.record(b.getId(),p.getId(),"PENDING_PAYMENT_CANCELLED","STAFF",null,p.getProviderCheckoutSessionId(),BigDecimal.ZERO,null);
        }else if(p.getStatus()==PaymentStatus.PENDING){p.markFailed();paymentAudit.record(b.getId(),p.getId(),"PENDING_PAYMENT_CANCELLED","STAFF",null,null,BigDecimal.ZERO,null);}
        BigDecimal refund=BigDecimal.ZERO.setScale(2);
        if(p.getStatus()==PaymentStatus.PAID||p.getStatus()==PaymentStatus.PARTIALLY_REFUNDED){
            BigDecimal already=jdbc.queryForObject("select coalesce(sum(amount),0) from refund where payment_id=(select id from booking_payment where booking_id=?) and status in ('PROCESSING','SUCCEEDED')",BigDecimal.class,b.getId());
            refund=p.getAmount().subtract(already).max(BigDecimal.ZERO).setScale(2,RoundingMode.DOWN);
        }
        b.cancel("ADMIN",reason.trim());
        expirePendingReschedules(b.getId());
        physicalLockActions.queueRemoval(b.getId(), "HOTEL_CANCELLED");
        jdbc.update("update access_credential set revoked_at=now() where booking_id=? and revoked_at is null",b.getId());
        jdbc.update("update notification set delivery_status='CANCELLED',updated_at=now(),last_error_code='booking_cancelled' where booking_id=? and template='ACCESS_CODE' and delivery_status in ('PENDING','PROCESSING')",b.getId());
        if(refund.signum()>0){UUID refundId=UUID.randomUUID();jdbc.update("insert into refund(id,booking_id,payment_id,amount,reason,idempotency_key) values(?,?,?,?,?,?) on conflict(idempotency_key) do nothing",refundId,b.getId(),jdbc.queryForObject("select id from booking_payment where booking_id=?",UUID.class,b.getId()),refund,"Hotel-initiated cancellation","hotel-cancel-"+b.getId());p.markRefundPending(p.getProviderPaymentId());paymentAudit.record(b.getId(),p.getId(),"REFUND_REQUESTED","STAFF",null,p.getProviderPaymentId(),refund,"hotel_cancellation");}
        notifications.enqueueCancellation(b);
        return new CancellationResult(b.getReference(),b.getStatus().name(),refund,"The hotel cancellation is recorded. Any eligible amount is being returned to the original payment method.");
    }

    private BigDecimal calculateRefund(Booking booking,BookingPayment payment){
        if(payment.getStatus()!=PaymentStatus.PAID&&payment.getStatus()!=PaymentStatus.PARTIALLY_REFUNDED&&payment.getStatus()!=PaymentStatus.REFUND_PENDING)return BigDecimal.ZERO.setScale(2);
        LocalDate today=LocalDate.now(HOTEL_ZONE);
        if(!booking.getCheckIn().isAfter(today))return BigDecimal.ZERO.setScale(2);
        long days=ChronoUnit.DAYS.between(today,booking.getCheckIn());
        List<Policy> policies=jdbc.query("select refund_percent,retained_deposit from cancellation_policy where active=true and effective_from<=? and minimum_days_before<=? order by minimum_days_before desc,effective_from desc limit 1",(rs,n)->new Policy(rs.getBigDecimal(1),rs.getBigDecimal(2)),today,days);
        if(policies.isEmpty())return BigDecimal.ZERO.setScale(2);
        Policy policy=policies.get(0);
        List<Policy> peak=jdbc.query("select refund_percent,retained_deposit from peak_season_rule where active=true and start_date<=? and end_date>? and minimum_days_before<=? order by refund_percent asc,retained_deposit desc",(rs,n)->new Policy(rs.getBigDecimal(1),rs.getBigDecimal(2)),booking.getCheckIn(),booking.getCheckIn(),days);
        BigDecimal percent=policy.percent, retained=policy.retained;
        if(!peak.isEmpty()){percent=percent.min(peak.get(0).percent);retained=retained.max(peak.get(0).retained);}
        BigDecimal gross=booking.getTotalAmount().multiply(percent).divide(new BigDecimal("100"),2,RoundingMode.DOWN).subtract(retained).max(BigDecimal.ZERO);
        BigDecimal alreadyRefunded=jdbc.queryForObject("select coalesce(sum(amount),0) from refund where payment_id=(select id from booking_payment where booking_id=?) and status in ('PROCESSING','SUCCEEDED')",BigDecimal.class,booking.getId());
        return gross.min(payment.getAmount().subtract(alreadyRefunded).max(BigDecimal.ZERO)).setScale(2,RoundingMode.DOWN);
    }
    private void expirePendingReschedules(UUID bookingId){
        var sessions=jdbc.query("select provider_checkout_session_id from reschedule_adjustment where booking_id=? and status='PENDING'",(rs,n)->rs.getString(1),bookingId);
        for(String session:sessions)if(session!=null&&!session.isBlank())try{gateway.expireCheckout(session);}catch(RuntimeException ignored){}
        jdbc.update("update reschedule_adjustment set status='EXPIRED',updated_at=now() where booking_id=? and status='PENDING'",bookingId);
    }
    private record Policy(BigDecimal percent,BigDecimal retained){}
    public record CancellationPreview(String reference,BigDecimal refundAmount,BigDecimal nonRefundableAmount,String explanation){}
    public record CancellationResult(String reference,String status,BigDecimal refundAmount,String message){}
}

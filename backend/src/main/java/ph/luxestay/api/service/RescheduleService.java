package ph.luxestay.api.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.luxestay.api.model.*;
import ph.luxestay.api.repository.BlockedDateRepository;
import ph.luxestay.api.repository.BookingPaymentRepository;
import ph.luxestay.api.repository.BookingRepository;
import ph.luxestay.api.repository.RoomUnitRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class RescheduleService {
    private static final List<BookingStatus> ACTIVE=List.of(BookingStatus.PENDING,BookingStatus.CONFIRMED,BookingStatus.RESCHEDULED);
    private static final ZoneId HOTEL_ZONE=ZoneId.of("Asia/Manila");
    private final BookingRepository bookings;private final BookingPaymentRepository payments;private final RoomUnitRepository units;private final BlockedDateRepository blocks;private final JdbcTemplate jdbc;private final BookingNotificationService notifications;private final AccessCredentialService credentials;
    private final PayMongoGateway gateway;private final String frontendBaseUrl;private final int holdMinutes;
    private final PaymentAuditLog paymentAudit;
    public RescheduleService(BookingRepository bookings,BookingPaymentRepository payments,RoomUnitRepository units,BlockedDateRepository blocks,JdbcTemplate jdbc,BookingNotificationService notifications,AccessCredentialService credentials,PayMongoGateway gateway,PaymentAuditLog paymentAudit,@Value("${app.frontend-base-url}") String frontendBaseUrl,@Value("${app.booking.hold-minutes:120}") int holdMinutes){this.bookings=bookings;this.payments=payments;this.units=units;this.blocks=blocks;this.jdbc=jdbc;this.notifications=notifications;this.credentials=credentials;this.gateway=gateway;this.paymentAudit=paymentAudit;this.frontendBaseUrl=frontendBaseUrl;this.holdMinutes=holdMinutes;}

    @Transactional
    public RescheduleResult reschedule(String reference,UUID customerId,LocalDate newCheckIn,LocalDate newCheckOut){
        Booking booking=bookings.lockByReferenceAndCustomer(reference,customerId).orElseThrow(()->new NotFoundException("BOOKING_NOT_FOUND","Booking could not be found."));
        if(booking.getStatus()!=BookingStatus.CONFIRMED&&booking.getStatus()!=BookingStatus.RESCHEDULED)throw new ConflictException("BOOKING_NOT_RESCHEDULABLE","Only confirmed reservations can be rescheduled.");
        BookingPayment payment=payments.findByBooking_Id(booking.getId()).orElseThrow();
        if(payment.getStatus()!=PaymentStatus.PAID&&payment.getStatus()!=PaymentStatus.PARTIALLY_REFUNDED)throw new ConflictException("PAYMENT_NOT_SETTLED","The reservation must be fully paid before rescheduling.");
        if(newCheckIn==null||newCheckOut==null||!newCheckOut.isAfter(newCheckIn)||newCheckIn.isBefore(LocalDate.now(HOTEL_ZONE)))throw new IllegalArgumentException("Choose a valid future check-in and check-out date.");
        if(newCheckIn.equals(booking.getCheckIn())&&newCheckOut.equals(booking.getCheckOut()))throw new IllegalArgumentException("Choose different dates from the current reservation.");
        long nights=ChronoUnit.DAYS.between(newCheckIn,newCheckOut);if(nights>30)throw new IllegalArgumentException("A stay can be at most 30 nights.");
        if(!booking.getCheckIn().isAfter(LocalDate.now(HOTEL_ZONE)))throw new ConflictException("STAY_ALREADY_STARTED","A stay that has started cannot be rescheduled.");
        var rules=jdbc.queryForMap("select minimum_days_before,free_changes from reschedule_policy where id=1");
        long days=ChronoUnit.DAYS.between(LocalDate.now(HOTEL_ZONE),booking.getCheckIn());
        if(days<((Number)rules.get("minimum_days_before")).intValue())throw new ConflictException("RESCHEDULE_WINDOW_CLOSED","The rescheduling window for this stay has closed.");
        Long used=jdbc.queryForObject("select count(*) from reschedule_history where booking_id=?",Long.class,booking.getId());
        if(used!=null&&used>=((Number)rules.get("free_changes")).intValue())throw new ConflictException("FREE_RESCHEDULE_USED","The included reschedule has already been used.");
        Long pending=jdbc.queryForObject("select count(*) from reschedule_adjustment where booking_id=? and status='PENDING'",Long.class,booking.getId());
        if(pending!=null&&pending>0)throw new ConflictException("RESCHEDULE_PAYMENT_PENDING","A date-change payment is already pending. Complete or wait for that checkout to expire first.");

        UUID roomId=booking.getRoomUnit().getRoom().getId();units.lockActiveUnitsForRoom(roomId);
        if(blocks.existsByRoomUnit_IdAndStartDateLessThanAndEndDateGreaterThan(booking.getRoomUnit().getId(),newCheckOut,newCheckIn)
                ||bookings.hasPendingRescheduleForUnit(booking.getRoomUnit().getId(),newCheckIn,newCheckOut)
                ||bookings.hasOverlappingBookingExcept(booking.getId(),booking.getRoomUnit().getId(),ACTIVE,newCheckIn,newCheckOut))
            throw new ConflictException("ROOM_UNAVAILABLE","Those new dates are unavailable. Choose another date range.");

        BigDecimal oldTotal=booking.getTotalAmount();
        BigDecimal newTotal=booking.getPricePerNightSnapshot().multiply(BigDecimal.valueOf(nights)).setScale(2,RoundingMode.UNNECESSARY);
        BigDecimal delta=newTotal.subtract(oldTotal).setScale(2,RoundingMode.UNNECESSARY);
        if(delta.signum()>0){
            UUID adjustmentId=UUID.randomUUID();LocalDate oldIn=booking.getCheckIn(),oldOut=booking.getCheckOut();
            jdbc.update("insert into reschedule_adjustment(id,booking_id,room_unit_id,actor_user_id,previous_check_in,previous_check_out,proposed_check_in,proposed_check_out,old_total,proposed_total,amount_due,expires_at) values(?,?,?,?,?,?,?,?,?,?,?,now()+(? * interval '1 minute'))",adjustmentId,booking.getId(),booking.getRoomUnit().getId(),customerId,oldIn,oldOut,newCheckIn,newCheckOut,booking.getTotalAmount(),newTotal,delta,holdMinutes);
            String checkoutUrl=null;String message="Complete the date-change payment to apply these dates. Your current reservation remains unchanged until PayMongo confirms it.";
            try{var session=gateway.createRescheduleCheckout(booking,adjustmentId,delta,frontendBaseUrl);jdbc.update("update reschedule_adjustment set provider_checkout_session_id=?,checkout_url=?,updated_at=now() where id=?",session.id(),session.url(),adjustmentId);checkoutUrl=session.url();}
            catch(RuntimeException e){jdbc.update("update reschedule_adjustment set status='FAILED',updated_at=now() where id=?",adjustmentId);message="The additional-payment checkout could not be created. Your existing dates are unchanged; please retry the date change.";}
            return new RescheduleResult(booking.getReference(),oldIn,oldOut,newCheckIn,newCheckOut,booking.getTotalAmount(),newTotal,delta,message,checkoutUrl);
        }
        LocalDate oldIn=booking.getCheckIn(),oldOut=booking.getCheckOut();
        booking.reschedule(newCheckIn,newCheckOut,newTotal);
        jdbc.update("insert into reschedule_history(id,booking_id,previous_check_in,previous_check_out,new_check_in,new_check_out,old_total,new_total,price_delta,actor_user_id) values(?,?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID(),booking.getId(),oldIn,oldOut,newCheckIn,newCheckOut,oldTotal,newTotal,delta,customerId);
        if(delta.signum()<0){
            BigDecimal refund=delta.abs();UUID refundId=UUID.randomUUID();UUID paymentId=jdbc.queryForObject("select id from booking_payment where booking_id=?",UUID.class,booking.getId());
            jdbc.update("insert into refund(id,booking_id,payment_id,amount,reason,idempotency_key) values(?,?,?,?,?,?)",refundId,booking.getId(),paymentId,refund,"Reschedule price difference","reschedule-"+booking.getId());
            payment.markRefundPending(payment.getProviderPaymentId());
            paymentAudit.record(booking.getId(), payment.getId(), "REFUND_REQUESTED", "CUSTOMER",
                    null, payment.getProviderPaymentId(), refund, "reschedule_price_difference");
        }
        jdbc.update("update notification set delivery_status='CANCELLED',updated_at=now(),last_error_code='booking_rescheduled' where booking_id=? and template='ACCESS_CODE' and delivery_status in ('PENDING','PROCESSING')",booking.getId());
        credentials.rotateForReschedule(booking);
        notifications.enqueueReschedule(booking);
        return new RescheduleResult(booking.getReference(),oldIn,oldOut,newCheckIn,newCheckOut,oldTotal,newTotal,delta,"Dates updated. Any lower-price difference is being refunded to the original payment method.",null);
    }
    @Transactional(readOnly=true)
    public ReschedulePreview preview(String reference,UUID customerId,LocalDate newCheckIn,LocalDate newCheckOut){
        Booking b=bookings.findByReferenceAndCustomerUserId(reference,customerId).orElseThrow(()->new NotFoundException("BOOKING_NOT_FOUND","Booking could not be found."));
        if((b.getStatus()!=BookingStatus.CONFIRMED&&b.getStatus()!=BookingStatus.RESCHEDULED)||!b.getCheckIn().isAfter(LocalDate.now(HOTEL_ZONE)))throw new ConflictException("BOOKING_NOT_RESCHEDULABLE","This reservation can no longer be rescheduled.");
        BookingPayment payment=payments.findByBooking_Id(b.getId()).orElseThrow();if(payment.getStatus()!=PaymentStatus.PAID&&payment.getStatus()!=PaymentStatus.PARTIALLY_REFUNDED)throw new ConflictException("PAYMENT_NOT_SETTLED","The reservation must be fully paid before rescheduling.");
        if(newCheckIn==null||newCheckOut==null||!newCheckOut.isAfter(newCheckIn)||newCheckIn.isBefore(LocalDate.now(HOTEL_ZONE)))throw new IllegalArgumentException("Choose a valid future check-in and check-out date.");
        if(newCheckIn.equals(b.getCheckIn())&&newCheckOut.equals(b.getCheckOut()))throw new IllegalArgumentException("Choose different dates from the current reservation.");
        long nights=ChronoUnit.DAYS.between(newCheckIn,newCheckOut);if(nights>30)throw new IllegalArgumentException("A stay can be at most 30 nights.");
        var rules=jdbc.queryForMap("select minimum_days_before,free_changes from reschedule_policy where id=1");
        long days=ChronoUnit.DAYS.between(LocalDate.now(HOTEL_ZONE),b.getCheckIn());
        if(days<((Number)rules.get("minimum_days_before")).intValue())throw new ConflictException("RESCHEDULE_WINDOW_CLOSED","The rescheduling window for this stay has closed.");
        Long used=jdbc.queryForObject("select count(*) from reschedule_history where booking_id=?",Long.class,b.getId());
        if(used!=null&&used>=((Number)rules.get("free_changes")).intValue())throw new ConflictException("FREE_RESCHEDULE_USED","The included reschedule has already been used.");
        BigDecimal total=b.getPricePerNightSnapshot().multiply(BigDecimal.valueOf(nights)).setScale(2,RoundingMode.UNNECESSARY);
        boolean available=!blocks.existsByRoomUnit_IdAndStartDateLessThanAndEndDateGreaterThan(b.getRoomUnit().getId(),newCheckOut,newCheckIn)
                &&!bookings.hasPendingRescheduleForUnit(b.getRoomUnit().getId(),newCheckIn,newCheckOut)
                &&!bookings.hasOverlappingBookingExcept(b.getId(),b.getRoomUnit().getId(),ACTIVE,newCheckIn,newCheckOut);
        return new ReschedulePreview(b.getReference(),newCheckIn,newCheckOut,total,total.subtract(b.getTotalAmount()),available,available?"Availability will be checked again when you confirm.":"Those dates are currently unavailable.");
    }
    @Transactional(readOnly=true)
    public PendingReschedule pendingCheckout(String reference,UUID customerId){Booking b=bookings.findByReferenceAndCustomerUserId(reference,customerId).orElseThrow(()->new NotFoundException("BOOKING_NOT_FOUND","Booking could not be found."));return jdbc.query("select proposed_check_in,proposed_check_out,amount_due,checkout_url,status,expires_at from reschedule_adjustment where booking_id=? and status='PENDING' order by created_at desc limit 1",rs->rs.next()?new PendingReschedule(rs.getObject(1,LocalDate.class),rs.getObject(2,LocalDate.class),rs.getBigDecimal(3),rs.getString(4),rs.getString(5),rs.getTimestamp(6).toInstant()):null,b.getId());}
    public record RescheduleResult(String reference,LocalDate oldCheckIn,LocalDate oldCheckOut,LocalDate checkIn,LocalDate checkOut,BigDecimal oldTotal,BigDecimal newTotal,BigDecimal priceDelta,String message,String checkoutUrl){}
    public record PendingReschedule(LocalDate checkIn,LocalDate checkOut,BigDecimal amountDue,String checkoutUrl,String status,java.time.Instant expiresAt){}
    public record ReschedulePreview(String reference,LocalDate checkIn,LocalDate checkOut,BigDecimal newTotal,BigDecimal priceDelta,boolean available,String message){}
}

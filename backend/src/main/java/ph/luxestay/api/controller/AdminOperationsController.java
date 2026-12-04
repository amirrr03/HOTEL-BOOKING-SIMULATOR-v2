package ph.luxestay.api.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import ph.luxestay.api.model.*;
import ph.luxestay.api.repository.BookingPaymentRepository;
import ph.luxestay.api.repository.BookingRepository;
import ph.luxestay.api.repository.RoomRepository;
import ph.luxestay.api.repository.RoomUnitRepository;
import ph.luxestay.api.service.BookingNotificationService;
import ph.luxestay.api.service.AccessCredentialService;
import ph.luxestay.api.service.CancellationService;
import ph.luxestay.api.service.NotFoundException;
import ph.luxestay.api.service.RoomImageStorageService;
import ph.luxestay.api.service.PaymentAuditLog;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static ph.luxestay.api.util.SqlTimestamps.utc;

@RestController
public class AdminOperationsController {
    private final JdbcTemplate jdbc;
    private final RoomRepository rooms;
    private final RoomUnitRepository units;
    private final BookingRepository bookings;
    private final BookingPaymentRepository payments;
    private final BookingNotificationService notifications;
    private final AccessCredentialService credentials;
    private final CancellationService cancellations;
    private final RoomImageStorageService imageStorage;
    private final PaymentAuditLog paymentAudit;

    public AdminOperationsController(JdbcTemplate jdbc, RoomRepository rooms, RoomUnitRepository units,
            BookingRepository bookings, BookingPaymentRepository payments,
            BookingNotificationService notifications, AccessCredentialService credentials, CancellationService cancellations, RoomImageStorageService imageStorage, PaymentAuditLog paymentAudit) {
        this.jdbc=jdbc; this.rooms=rooms; this.units=units; this.bookings=bookings;
        this.payments=payments; this.notifications=notifications; this.credentials=credentials; this.cancellations=cancellations; this.imageStorage=imageStorage; this.paymentAudit=paymentAudit;
    }

    @GetMapping("/api/v1/admin/rooms")
    public List<Map<String,Object>> rooms(){return jdbc.queryForList("select r.id,r.slug,r.name,r.description,r.max_guests,r.price_per_night,r.active,count(u.id) filter(where u.active) as active_units from room r left join room_unit u on u.room_id=r.id group by r.id order by r.name");}
    @GetMapping("/api/v1/admin/hotel")
    public Map<String,Object> hotel(){var rows=jdbc.queryForList("select id,name,description,address,latitude,longitude,phone,email,timezone from hotel order by created_at limit 1");if(rows.isEmpty())throw new NotFoundException("HOTEL_NOT_CONFIGURED","Hotel profile is not configured yet.");return rows.get(0);}
    @PostMapping("/api/v1/admin/hotel") @Transactional
    public Map<String,Object> createHotel(@Valid @RequestBody HotelWrite body,@AuthenticationPrincipal Jwt jwt){if(jdbc.queryForObject("select count(*) from hotel",Integer.class)>0)throw new IllegalArgumentException("Hotel profile already exists; update it instead.");validateCoordinates(body.latitude(),body.longitude());UUID id=UUID.randomUUID();jdbc.update("insert into hotel(id,name,description,address,latitude,longitude,phone,email) values(?,?,?,?,?,?,?,?)",id,body.name(),body.description(),body.address(),body.latitude(),body.longitude(),body.phone(),body.email());audit(jwt,"HOTEL_PROFILE_CREATED","hotel",id,Map.of());return Map.of("message","Hotel profile created.");}
    @PutMapping("/api/v1/admin/hotel") @Transactional
    public Map<String,Object> updateHotel(@Valid @RequestBody HotelWrite body,@AuthenticationPrincipal Jwt jwt){validateCoordinates(body.latitude(),body.longitude());UUID id=jdbc.query("select id from hotel order by created_at limit 1",rs->rs.next()?rs.getObject(1,UUID.class):null);if(id==null)throw new NotFoundException("HOTEL_NOT_CONFIGURED","Hotel profile is not configured yet.");jdbc.update("update hotel set name=?,description=?,address=?,latitude=?,longitude=?,phone=?,email=? where id=?",body.name(),body.description(),body.address(),body.latitude(),body.longitude(),body.phone(),body.email(),id);audit(jwt,"HOTEL_PROFILE_UPDATED","hotel",id,Map.of());return Map.of("message","Hotel profile updated.");}

    @PostMapping("/api/v1/admin/rooms") @Transactional
    public Map<String,Object> createRoom(@Valid @RequestBody RoomWrite body,@AuthenticationPrincipal Jwt jwt){
        if(body.active())throw new IllegalArgumentException("Create the room as inactive, add at least one photo, then activate it.");
        UUID id=UUID.randomUUID();jdbc.update("insert into room(id,slug,name,description,max_guests,price_per_night,active) values(?,?,?,?,?,?,?)",id,body.slug(),body.name(),body.description(),body.maxGuests(),body.pricePerNight(),body.active());audit(jwt,"ROOM_CREATED","room",id,Map.of("slug",body.slug()));return Map.of("id",id,"message","Room created.");
    }
    @PutMapping("/api/v1/admin/rooms/{id}") @Transactional
    public Map<String,Object> updateRoom(@PathVariable UUID id,@Valid @RequestBody RoomWrite body,@AuthenticationPrincipal Jwt jwt){
        UUID lockedRoomId=jdbc.query("select id from room where id=? for update", rs -> rs.next() ? rs.getObject(1, UUID.class) : null, id);
        if(lockedRoomId==null)throw new NotFoundException("ROOM_NOT_FOUND","Room could not be found.");
        if(body.active()){
            if(jdbc.queryForObject("select count(*) from room_image where room_id=?",Long.class,id)<1)
                throw new IllegalArgumentException("Add at least one room photo before activating this room.");
            if(jdbc.queryForObject("select count(*) from bed_configuration where room_id=? and illustration_url is not null and trim(illustration_url)<>''",Long.class,id)<1)
                throw new IllegalArgumentException("Add a bed setup with an illustration before activating this room.");
        }
        if(jdbc.update("update room set slug=?,name=?,description=?,max_guests=?,price_per_night=?,active=? where id=?",body.slug(),body.name(),body.description(),body.maxGuests(),body.pricePerNight(),body.active(),id)!=1)throw new NotFoundException("ROOM_NOT_FOUND","Room could not be found.");
        audit(jwt,"ROOM_UPDATED","room",id,Map.of("slug",body.slug()));return Map.of("id",id,"message","Room updated.");
    }
    @PostMapping("/api/v1/admin/rooms/{id}/units") @Transactional
    public Map<String,Object> addUnit(@PathVariable UUID id,@Valid @RequestBody UnitWrite body,@AuthenticationPrincipal Jwt jwt){
        if(!rooms.existsById(id))throw new NotFoundException("ROOM_NOT_FOUND","Room could not be found.");UUID unit=UUID.randomUUID();jdbc.update("insert into room_unit(id,room_id,room_number,active) values(?,?,?,true)",unit,id,body.roomNumber());audit(jwt,"ROOM_UNIT_CREATED","room_unit",unit,Map.of("roomId",id.toString()));return Map.of("id",unit,"message","Room unit created.");
    }
    @GetMapping("/api/v1/admin/rooms/{id}/units")
    public List<Map<String,Object>> units(@PathVariable UUID id){return jdbc.queryForList("select u.id,u.room_number,u.active from room_unit u where u.room_id=? order by u.room_number",id);}
    @PostMapping("/api/v1/admin/rooms/{id}/images") @Transactional
    public Map<String,Object> addRoomImage(@PathVariable UUID id,@Valid @RequestBody ImageWrite body,@AuthenticationPrincipal Jwt jwt){if(!rooms.existsById(id))throw new NotFoundException("ROOM_NOT_FOUND","Room could not be found.");if(!isSafeImageUrl(body.imageUrl()))throw new IllegalArgumentException("Image URL must be HTTPS or a same-site path.");UUID image=UUID.randomUUID();jdbc.update("insert into room_image(id,room_id,image_url,alt_text,sort_order) values(?,?,?,?,?)",image,id,body.imageUrl(),body.altText(),body.sortOrder());audit(jwt,"ROOM_IMAGE_ADDED","room_image",image,Map.of("roomId",id.toString()));return Map.of("id",image,"message","Room photo added.");}
    @DeleteMapping("/api/v1/admin/rooms/images/{imageId}") @Transactional
    public Map<String,Object> deleteRoomImage(@PathVariable UUID imageId,@AuthenticationPrincipal Jwt jwt){
        UUID roomId=jdbc.query("select room_id from room_image where id=?",rs->rs.next()?rs.getObject(1,UUID.class):null,imageId);
        if(roomId==null)throw new NotFoundException("IMAGE_NOT_FOUND","Room photo could not be found.");
        jdbc.query("select id from room where id=? for update",rs->rs.next()?rs.getObject(1,UUID.class):null,roomId);
        var rows=jdbc.query("select i.storage_provider,i.storage_public_id,i.room_id,r.active,(select count(*) from room_image remaining where remaining.room_id=i.room_id) image_count from room_image i join room r on r.id=i.room_id where i.id=?",(rs,n)->new Object[]{rs.getString("storage_provider"),rs.getString("storage_public_id"),rs.getObject("room_id",UUID.class),rs.getBoolean("active"),rs.getLong("image_count")},imageId);if(rows.isEmpty())throw new NotFoundException("IMAGE_NOT_FOUND","Room photo could not be found.");Object[] row=rows.get(0);if((boolean)row[3]&&(long)row[4]<=1)throw new IllegalArgumentException("Add a replacement photo or deactivate the room before removing its last photo.");if("CLOUDINARY".equals(row[0])&&row[1]!=null)imageStorage.delete((String)row[1]);jdbc.update("delete from room_image where id=?",imageId);audit(jwt,"ROOM_IMAGE_REMOVED","room_image",imageId,Map.of("roomId",row[2].toString()));return Map.of("message","Room photo removed.");}
    @PostMapping("/api/v1/admin/rooms/{id}/amenities") @Transactional
    public Map<String,Object> addAmenity(@PathVariable UUID id,@Valid @RequestBody AmenityWrite body,@AuthenticationPrincipal Jwt jwt){if(!rooms.existsById(id))throw new NotFoundException("ROOM_NOT_FOUND","Room could not be found.");UUID amenity=UUID.randomUUID();jdbc.update("insert into room_amenity(id,room_id,name,sort_order) values(?,?,?,?)",amenity,id,body.name(),body.sortOrder());audit(jwt,"ROOM_AMENITY_ADDED","room_amenity",amenity,Map.of("roomId",id.toString()));return Map.of("id",amenity,"message","Amenity added.");}
    @DeleteMapping("/api/v1/admin/rooms/amenities/{amenityId}") @Transactional
    public Map<String,Object> deleteAmenity(@PathVariable UUID amenityId,@AuthenticationPrincipal Jwt jwt){int count=jdbc.update("delete from room_amenity where id=?",amenityId);if(count==0)throw new NotFoundException("AMENITY_NOT_FOUND","Amenity could not be found.");audit(jwt,"ROOM_AMENITY_REMOVED","room_amenity",amenityId,Map.of());return Map.of("message","Amenity removed.");}
    @PostMapping("/api/v1/admin/rooms/{id}/beds") @Transactional
    public Map<String,Object> addBed(@PathVariable UUID id,@Valid @RequestBody BedWrite body,@AuthenticationPrincipal Jwt jwt){if(!rooms.existsById(id))throw new NotFoundException("ROOM_NOT_FOUND","Room could not be found.");if(!List.of("SINGLE","DOUBLE","QUEEN","KING","BUNK","SOFA_BED","OTHER").contains(body.bedType())||!List.of("SINGLE","DOUBLE","QUEEN","KING","OTHER").contains(body.size()))throw new IllegalArgumentException("Choose a supported bed type and size.");if(body.illustrationUrl()!=null&&!body.illustrationUrl().isBlank()&&!isSafeImageUrl(body.illustrationUrl()))throw new IllegalArgumentException("Bed illustration must be HTTPS or a same-site path.");UUID bed=UUID.randomUUID();jdbc.update("insert into bed_configuration(id,room_id,bed_type,size,bed_count,illustration_url) values(?,?,?,?,?,?)",bed,id,body.bedType(),body.size(),body.count(),body.illustrationUrl());audit(jwt,"ROOM_BED_ADDED","bed_configuration",bed,Map.of("roomId",id.toString()));return Map.of("id",bed,"message","Bed configuration added.");}
    @PostMapping("/api/v1/admin/units/{id}/blocks") @Transactional
    public Map<String,Object> block(@PathVariable UUID id,@Valid @RequestBody BlockWrite body,@AuthenticationPrincipal Jwt jwt){
        RoomUnit roomUnit=units.findById(id).orElseThrow(()->new NotFoundException("ROOM_UNIT_NOT_FOUND","Room unit could not be found."));units.lockActiveUnitsForRoom(roomUnit.getRoom().getId());if(!body.endDate().isAfter(body.startDate()))throw new IllegalArgumentException("End date must be after start date.");
        if(bookings.hasOverlappingBooking(id,List.of(BookingStatus.PENDING,BookingStatus.CONFIRMED,BookingStatus.RESCHEDULED),body.startDate(),body.endDate())||bookings.hasPendingRescheduleForUnit(id,body.startDate(),body.endDate()))throw new IllegalArgumentException("The selected dates overlap an active reservation or pending date change.");
        UUID block=UUID.randomUUID();jdbc.update("insert into blocked_date(id,room_unit_id,start_date,end_date,reason) values(?,?,?,?,?)",block,id,body.startDate(),body.endDate(),body.reason());audit(jwt,"DATES_BLOCKED","blocked_date",block,Map.of("roomUnitId",id.toString()));return Map.of("id",block,"message","Dates blocked.");
    }
    @DeleteMapping("/api/v1/admin/blocks/{id}") @Transactional
    public Map<String,Object> unblock(@PathVariable UUID id,@AuthenticationPrincipal Jwt jwt){int count=jdbc.update("delete from blocked_date where id=?",id);if(count==0)throw new NotFoundException("BLOCK_NOT_FOUND","Date block could not be found.");audit(jwt,"DATE_BLOCK_REMOVED","blocked_date",id,Map.of());return Map.of("message","Date block removed.");}
    @GetMapping("/api/v1/admin/blocks")
    public List<Map<String,Object>> blocks(){return jdbc.queryForList("select b.id,b.room_unit_id,u.room_number,r.name room_name,b.start_date,b.end_date,b.reason from blocked_date b join room_unit u on u.id=b.room_unit_id join room r on r.id=u.room_id where b.end_date>=current_date order by b.start_date limit 200");}
    @GetMapping("/api/v1/admin/bookings")
    public List<Map<String,Object>> bookings(@RequestParam(defaultValue="50") @Min(1) @Max(200) int limit){return jdbc.queryForList("select b.reference,b.status,b.guest_name,b.guest_email,b.guest_phone,b.room_name_snapshot,b.check_in,b.check_out,b.total_amount,p.status payment_status,p.amount paid_amount,p.provider_payment_id,b.created_at from booking b join booking_payment p on p.booking_id=b.id order by b.created_at desc limit ?",limit);}

    @GetMapping("/api/v1/admin/bookings/{reference}/payment-events")
    public List<Map<String,Object>> paymentEvents(@PathVariable String reference) {
        UUID bookingId = jdbc.query("select id from booking where reference=?", rs -> rs.next() ? rs.getObject(1, UUID.class) : null, reference);
        if (bookingId == null) throw new NotFoundException("BOOKING_NOT_FOUND", "Booking could not be found.");
        return jdbc.queryForList("select event_type,actor_type,provider_event_id,provider_object_id,amount,currency,detail_code,created_at from payment_audit_log where booking_id=? order by created_at asc", bookingId);
    }

    @PostMapping("/api/v1/admin/bookings/{reference}/confirm-cash") @Transactional
    public Map<String,Object> confirmCash(@PathVariable String reference,@AuthenticationPrincipal Jwt jwt){
        Booking b=bookings.lockByReference(reference).orElseThrow(()->new NotFoundException("BOOKING_NOT_FOUND","Booking could not be found."));BookingPayment p=payments.findByBooking_Id(b.getId()).orElseThrow();
        if(b.getPaymentMethod()!=PaymentMethod.CASH||b.getStatus()!=BookingStatus.PENDING||p.getStatus()!=PaymentStatus.PENDING)throw new IllegalArgumentException("Only a pending cash reservation can be confirmed.");
        p.markPaid("cash-confirmed-by-"+jwt.getSubject());paymentAudit.record(b.getId(),p.getId(),"CASH_PAYMENT_CONFIRMED","STAFF",null,null,p.getAmount(),null);b.confirm();notifications.enqueueConfirmation(b);credentials.createForConfirmedBooking(b);audit(jwt,"CASH_PAYMENT_CONFIRMED","booking",b.getId(),Map.of("reference",reference));return Map.of("reference",reference,"status",b.getStatus().name());
    }
    @PostMapping("/api/v1/admin/bookings/{reference}/cancel") @Transactional
    public CancellationService.CancellationResult cancelByHotel(@PathVariable String reference,@Valid @RequestBody AdminCancelWrite body,@AuthenticationPrincipal Jwt jwt){var result=cancellations.cancelByHotel(reference,body.reason());audit(jwt,"HOTEL_CANCELLED_BOOKING","booking",reference,Map.of("reason",body.reason()));return result;}
    @GetMapping("/api/v1/admin/refunds")
    public List<Map<String,Object>> refunds(@RequestParam(defaultValue="50") @Min(1) @Max(200) int limit){return jdbc.queryForList("select r.id,r.booking_id,b.reference,r.amount,r.reason,r.status,r.attempts,r.last_error_code,r.created_at,p.provider, r.provider_payment_id from refund r join booking b on b.id=r.booking_id join booking_payment p on p.id=r.payment_id order by r.created_at desc limit ?",limit);}
    @PostMapping("/api/v1/admin/refunds/{id}/retry") @Transactional
    public Map<String,Object> retryRefund(@PathVariable UUID id,@AuthenticationPrincipal Jwt jwt){int count=jdbc.update("update refund set status='PENDING',attempts=0,next_attempt_at=now(),last_error_code=null,updated_at=now() where id=? and status='FAILED'",id);if(count==0)throw new IllegalArgumentException("Only a failed refund can be retried.");audit(jwt,"REFUND_RETRIED","refund",id,Map.of());return Map.of("message","Refund queued for retry.");}
    @PostMapping("/api/v1/admin/refunds/{id}/mark-cash-refunded") @Transactional
    public Map<String,Object> markCashRefunded(@PathVariable UUID id,@Valid @RequestBody ManualRefundWrite body,@AuthenticationPrincipal Jwt jwt){
        var rows=jdbc.query("select r.payment_id,r.booking_id,r.amount from refund r join booking_payment p on p.id=r.payment_id where r.id=? and r.status='PENDING' and p.provider='CASH' and r.provider_payment_id is null",
                (rs,n)->new Object[]{rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getBigDecimal(3)},id);
        if(rows.isEmpty())throw new IllegalArgumentException("Only a pending cash refund can be marked as returned.");
        UUID paymentId=(UUID)rows.get(0)[0],bookingId=(UUID)rows.get(0)[1];BigDecimal amount=(BigDecimal)rows.get(0)[2];
        int updated=jdbc.update("update refund set status='SUCCEEDED',reason=left(reason||' · manual cash refund: '||?,500),completed_at=now(),updated_at=now(),last_error_code='manual_cash_refund' where id=? and status='PENDING'",body.reason(),id);
        if(updated==0)throw new IllegalArgumentException("The cash refund has already changed state.");
        BigDecimal refunded=jdbc.queryForObject("select coalesce(sum(amount),0) from refund where payment_id=? and status='SUCCEEDED'",BigDecimal.class,paymentId);
        BookingPayment payment=payments.findById(paymentId).orElseThrow();
        if(refunded.compareTo(payment.getAmount())>=0)payment.markRefunded();else payment.markPartiallyRefunded();
        paymentAudit.record(bookingId,paymentId,"CASH_REFUND_CONFIRMED","STAFF",null,id.toString(),amount,null);
        bookings.findById(bookingId).ifPresent(notifications::enqueueRefund);
        audit(jwt,"CASH_REFUND_MARKED_RETURNED","refund",id,Map.of("reason",body.reason()));return Map.of("message","Cash refund marked as returned.");
    }
    @PostMapping("/api/v1/admin/refunds/{id}/adjust") @Transactional
    public Map<String,Object> adjustRefund(@PathVariable UUID id,@Valid @RequestBody RefundAdjustmentWrite body,@AuthenticationPrincipal Jwt jwt){
        var rows=jdbc.query("select r.payment_id,r.status from refund r where r.id=? for update",(rs,n)->new Object[]{rs.getObject(1,UUID.class),rs.getString(2)},id);if(rows.isEmpty())throw new NotFoundException("REFUND_NOT_FOUND","Refund could not be found.");UUID paymentId=(UUID)rows.get(0)[0];String status=(String)rows.get(0)[1];if(!List.of("PENDING","FAILED").contains(status))throw new IllegalArgumentException("Only pending or failed refunds can be adjusted.");jdbc.queryForObject("select id from booking_payment where id=? for update",UUID.class,paymentId);
        BigDecimal available=jdbc.queryForObject("select greatest(p.amount-coalesce((select sum(r2.amount) from refund r2 where r2.payment_id=p.id and r2.id<>? and r2.status in ('PENDING','PROCESSING','SUCCEEDED')),0),0) from booking_payment p where p.id=?",BigDecimal.class,id,paymentId);if(body.amount().compareTo(available)>0)throw new IllegalArgumentException("Refund cannot exceed the remaining captured amount.");
        jdbc.update("update refund set amount=?,reason=left(reason||' · staff adjustment: '||?,500),status='PENDING',attempts=0,next_attempt_at=now(),last_error_code=null,updated_at=now() where id=?",body.amount(),body.reason(),id);audit(jwt,"REFUND_AMOUNT_ADJUSTED","refund",id,Map.of("amount",body.amount().toPlainString(),"reason",body.reason()));return Map.of("message","Adjusted refund queued.");
    }
    @GetMapping("/api/v1/admin/policies/cancellation")
    public List<Map<String,Object>> cancellationPolicies(){return jdbc.queryForList("select id,minimum_days_before,refund_percent,retained_deposit,effective_from,active from cancellation_policy order by effective_from desc,minimum_days_before desc");}
    @PutMapping("/api/v1/admin/policies/cancellation/{id}") @Transactional
    public Map<String,Object> updatePolicy(@PathVariable UUID id,@Valid @RequestBody PolicyWrite body,@AuthenticationPrincipal Jwt jwt){int count=jdbc.update("update cancellation_policy set minimum_days_before=?,refund_percent=?,retained_deposit=?,effective_from=?,active=? where id=?",body.minimumDaysBefore(),body.refundPercent(),body.retainedDeposit(),body.effectiveFrom(),body.active(),id);if(count==0)throw new NotFoundException("POLICY_NOT_FOUND","Policy could not be found.");audit(jwt,"CANCELLATION_POLICY_UPDATED","cancellation_policy",id,Map.of());return Map.of("message","Cancellation policy updated.");}
    @GetMapping("/api/v1/admin/policies/peak-season")
    public List<Map<String,Object>> peakSeasonPolicies(){return jdbc.queryForList("select id,name,start_date,end_date,minimum_days_before,refund_percent,retained_deposit,active from peak_season_rule order by start_date desc limit 200");}
    @PostMapping("/api/v1/admin/policies/peak-season") @Transactional
    public Map<String,Object> createPeakSeason(@Valid @RequestBody PeakSeasonWrite body,@AuthenticationPrincipal Jwt jwt){if(!body.endDate().isAfter(body.startDate()))throw new IllegalArgumentException("Peak season end date must be after its start date.");UUID id=UUID.randomUUID();jdbc.update("insert into peak_season_rule(id,name,start_date,end_date,minimum_days_before,refund_percent,retained_deposit,active) values(?,?,?,?,?,?,?,?)",id,body.name(),body.startDate(),body.endDate(),body.minimumDaysBefore(),body.refundPercent(),body.retainedDeposit(),body.active());audit(jwt,"PEAK_SEASON_RULE_CREATED","peak_season_rule",id,Map.of("name",body.name()));return Map.of("id",id,"message","Peak-season rule created.");}
    @PutMapping("/api/v1/admin/policies/peak-season/{id}") @Transactional
    public Map<String,Object> updatePeakSeason(@PathVariable UUID id,@Valid @RequestBody PeakSeasonWrite body,@AuthenticationPrincipal Jwt jwt){if(!body.endDate().isAfter(body.startDate()))throw new IllegalArgumentException("Peak season end date must be after its start date.");int count=jdbc.update("update peak_season_rule set name=?,start_date=?,end_date=?,minimum_days_before=?,refund_percent=?,retained_deposit=?,active=? where id=?",body.name(),body.startDate(),body.endDate(),body.minimumDaysBefore(),body.refundPercent(),body.retainedDeposit(),body.active(),id);if(count==0)throw new NotFoundException("POLICY_NOT_FOUND","Peak-season rule could not be found.");audit(jwt,"PEAK_SEASON_RULE_UPDATED","peak_season_rule",id,Map.of("name",body.name()));return Map.of("message","Peak-season rule updated.");}
    @DeleteMapping("/api/v1/admin/policies/peak-season/{id}") @Transactional
    public Map<String,Object> deletePeakSeason(@PathVariable UUID id,@AuthenticationPrincipal Jwt jwt){int count=jdbc.update("delete from peak_season_rule where id=?",id);if(count==0)throw new NotFoundException("POLICY_NOT_FOUND","Peak-season rule could not be found.");audit(jwt,"PEAK_SEASON_RULE_REMOVED","peak_season_rule",id,Map.of());return Map.of("message","Peak-season rule removed.");}
    @GetMapping("/api/v1/admin/policies/operations")
    public Map<String,Object> operationalPolicy(){return jdbc.queryForMap("select cash_hold_minutes,passcode_release_hours,early_checkout_refund_percent,hotel_check_in_time,hotel_check_out_time from operational_policy where id=1");}
    @PutMapping("/api/v1/admin/policies/operations") @Transactional
    public Map<String,Object> updateOperationalPolicy(@Valid @RequestBody OperationalPolicyWrite body,@AuthenticationPrincipal Jwt jwt){jdbc.update("update operational_policy set cash_hold_minutes=?,passcode_release_hours=?,early_checkout_refund_percent=?,hotel_check_in_time=?,hotel_check_out_time=?,updated_at=now() where id=1",body.cashHoldMinutes(),body.passcodeReleaseHours(),body.earlyCheckoutRefundPercent(),body.hotelCheckInTime(),body.hotelCheckOutTime());audit(jwt,"OPERATIONAL_POLICY_UPDATED","operational_policy","1",Map.of("cashHoldMinutes",String.valueOf(body.cashHoldMinutes()),"passcodeReleaseHours",String.valueOf(body.passcodeReleaseHours()),"earlyCheckoutRefundPercent",body.earlyCheckoutRefundPercent().toPlainString(),"hotelCheckInTime",body.hotelCheckInTime().toString(),"hotelCheckOutTime",body.hotelCheckOutTime().toString()));return Map.of("message","Operational policy updated.");}
    @GetMapping("/api/v1/admin/policies/reschedule")
    public Map<String,Object> reschedulePolicy(){return jdbc.queryForMap("select minimum_days_before,free_changes from reschedule_policy where id=1");}
    @PutMapping("/api/v1/admin/policies/reschedule") @Transactional
    public Map<String,Object> updateReschedulePolicy(@Valid @RequestBody ReschedulePolicyWrite body,@AuthenticationPrincipal Jwt jwt){jdbc.update("update reschedule_policy set minimum_days_before=?,free_changes=?,updated_at=now() where id=1",body.minimumDaysBefore(),body.freeChanges());audit(jwt,"RESCHEDULE_POLICY_UPDATED","reschedule_policy","1",Map.of("minimumDaysBefore",String.valueOf(body.minimumDaysBefore()),"freeChanges",String.valueOf(body.freeChanges())));return Map.of("message","Reschedule policy updated.");}
    @GetMapping("/api/v1/admin/audit")
    public List<Map<String,Object>> auditLog(@RequestParam(defaultValue="50") @Min(1) @Max(200) int limit){return jdbc.queryForList("select id,actor_user_id,action,entity_type,entity_id,details,created_at from admin_audit_log order by created_at desc limit ?",limit);}
    @GetMapping("/api/v1/admin/reports/cancellations")
    public Map<String,Object> cancellationReport(@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to){
        ZoneId zone=ZoneId.of("Asia/Manila");LocalDate end=to==null?LocalDate.now(zone):to;LocalDate start=from==null?end.minusMonths(12):from;
        if(end.isBefore(start)||ChronoUnit.DAYS.between(start,end)>366)throw new IllegalArgumentException("Choose a report range of at most 366 days.");
        java.time.Instant startAt=start.atStartOfDay(zone).toInstant(),endAt=end.plusDays(1).atStartOfDay(zone).toInstant();
        var monthly=jdbc.queryForList("select date_trunc('month',created_at at time zone 'Asia/Manila')::date month,count(*) bookings,count(*) filter(where cancelled_at is not null and date_trunc('month',cancelled_at at time zone 'Asia/Manila')=date_trunc('month',created_at at time zone 'Asia/Manila')) cancellations,case when count(*)=0 then 0 else round(100.0*count(*) filter(where cancelled_at is not null and date_trunc('month',cancelled_at at time zone 'Asia/Manila')=date_trunc('month',created_at at time zone 'Asia/Manila'))/count(*),2) end cancellation_rate_percent from booking where created_at>=? and created_at<? group by 1 order by 1",utc(startAt),utc(endAt));
        var reasons=jdbc.queryForList("select date_trunc('month',b.cancelled_at at time zone 'Asia/Manila')::date month,b.cancelled_by,coalesce(nullif(trim(b.cancellation_reason),''),'Not provided') reason,count(distinct b.id) cancellations,coalesce(sum(r.amount) filter(where r.status='SUCCEEDED'),0) refund_amount from booking b left join refund r on r.booking_id=b.id where b.cancelled_at>=? and b.cancelled_at<? group by 1,2,3 order by 1 desc,cancellations desc",utc(startAt),utc(endAt));
        return Map.of("from",start,"to",end,"monthly",monthly,"reasons",reasons);
    }

    @PostMapping("/api/v1/support/tickets") @Transactional
    public Map<String,Object> createTicket(@Valid @RequestBody TicketWrite body,@AuthenticationPrincipal Jwt jwt){UUID user=jwt==null?null:UUID.fromString(jwt.getSubject());if(user!=null){var enabled=jdbc.query("select enabled from app_user where id=? for key share",(rs,n)->rs.getBoolean(1),user);if(enabled.isEmpty()||!enabled.get(0))throw new IllegalArgumentException("Sign in again before contacting support.");}UUID id=UUID.randomUUID();UUID bookingId=null;if(body.bookingReference()!=null&&!body.bookingReference().isBlank())bookingId=jdbc.query("select id from booking where reference=?",rs->rs.next()?rs.getObject(1,UUID.class):null,body.bookingReference());jdbc.update("insert into support_ticket(id,customer_user_id,booking_id,email,subject,message) values(?,?,?,?,?,?)",id,user,bookingId,body.email(),body.subject(),body.message());jdbc.update("insert into support_ticket_message(id,ticket_id,actor_user_id,is_staff,message) values(?,?,?,false,?)",UUID.randomUUID(),id,user,body.message());return Map.of("ticketId",id,"status","OPEN","message","Support request received.");}
    @GetMapping("/api/v1/staff/support/tickets")
    public List<Map<String,Object>> tickets(@RequestParam(defaultValue="OPEN") String status){if(!List.of("OPEN","IN_PROGRESS","RESOLVED","CLOSED","ALL").contains(status))throw new IllegalArgumentException("Invalid ticket status.");return status.equals("ALL")?jdbc.queryForList("select id,email,subject,status,priority,booking_id,assigned_to,created_at,updated_at from support_ticket order by updated_at desc limit 200"):jdbc.queryForList("select id,email,subject,status,priority,booking_id,assigned_to,created_at,updated_at from support_ticket where status=? order by updated_at desc limit 200",status);}
    @GetMapping("/api/v1/staff/support/tickets/{id}")
    public Map<String,Object> ticketMessages(@PathVariable UUID id){var ticket=jdbc.queryForList("select id,email,subject,status,priority,booking_id,assigned_to,created_at,updated_at from support_ticket where id=?",id);if(ticket.isEmpty())throw new NotFoundException("TICKET_NOT_FOUND","Support ticket could not be found.");var messages=jdbc.queryForList("select id,actor_user_id,is_staff,message,created_at from support_ticket_message where ticket_id=? order by created_at",id);return Map.of("ticket",ticket.get(0),"messages",messages);}
    @PostMapping("/api/v1/staff/support/tickets/{id}/reply") @Transactional
    public Map<String,Object> reply(@PathVariable UUID id,@Valid @RequestBody ReplyWrite body,@AuthenticationPrincipal Jwt jwt){UUID user=UUID.fromString(jwt.getSubject());int count=jdbc.update("insert into support_ticket_message(id,ticket_id,actor_user_id,is_staff,message) select ?,id,?,true,? from support_ticket where id=?",UUID.randomUUID(),user,body.message(),id);if(count==0)throw new NotFoundException("TICKET_NOT_FOUND","Support ticket could not be found.");jdbc.update("update support_ticket set status='IN_PROGRESS',updated_at=now() where id=?",id);audit(jwt,"SUPPORT_REPLY_ADDED","support_ticket",id,Map.of());return Map.of("message","Reply added.");}
    @PutMapping("/api/v1/staff/support/tickets/{id}/status") @Transactional
    public Map<String,Object> ticketStatus(@PathVariable UUID id,@Valid @RequestBody TicketStatusWrite body,@AuthenticationPrincipal Jwt jwt){int count=jdbc.update("update support_ticket set status=?,priority=?,assigned_to=?,updated_at=now() where id=?",body.status(),body.priority(),body.assignedTo(),id);if(count==0)throw new NotFoundException("TICKET_NOT_FOUND","Support ticket could not be found.");audit(jwt,"SUPPORT_TICKET_UPDATED","support_ticket",id,Map.of("status",body.status()));return Map.of("message","Ticket updated.");}

    private void audit(Jwt jwt,String action,String entity,Object id,Map<String,String> details){UUID actor=jwt==null?null:UUID.fromString(jwt.getSubject());String json="{}";if(!details.isEmpty()){StringBuilder b=new StringBuilder("{");details.forEach((k,v)->{if(b.length()>1)b.append(',');b.append('"').append(k.replace("\"","\\\"")).append("\":\"").append(v.replace("\"","\\\"")).append('"');});json=b.append('}').toString();}jdbc.update("insert into admin_audit_log(actor_user_id,action,entity_type,entity_id,details) values(?,?,?,?,cast(? as jsonb))",actor,action,entity,String.valueOf(id),json);}
    private void validateCoordinates(BigDecimal lat,BigDecimal lon){if((lat==null)!=(lon==null))throw new IllegalArgumentException("Provide both map coordinates or leave both empty.");if(lat!=null&&(lat.compareTo(new BigDecimal("-90"))<0||lat.compareTo(new BigDecimal("90"))>0||lon.compareTo(new BigDecimal("-180"))<0||lon.compareTo(new BigDecimal("180"))>0))throw new IllegalArgumentException("Map coordinates are out of range.");}
    private boolean isSafeImageUrl(String value){if(value.startsWith("/")&&!value.startsWith("//")&&!value.contains("\\"))return true;try{var uri=java.net.URI.create(value);return "https".equalsIgnoreCase(uri.getScheme())&&uri.getHost()!=null;}catch(IllegalArgumentException e){return false;}}
    public record RoomWrite(@NotBlank @Size(max=100) String slug,@NotBlank @Size(max=160) String name,@NotNull String description,@Min(1) @Max(20) int maxGuests,@NotNull @DecimalMin("0.00") BigDecimal pricePerNight,boolean active){}
    public record HotelWrite(@NotBlank @Size(max=160) String name,@NotNull String description,String address,@DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,@DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,@Size(max=40) String phone,@Email @Size(max=254) String email){}
    public record ImageWrite(@NotBlank @Size(max=2048) String imageUrl,@NotBlank @Size(max=240) String altText,@Min(0) int sortOrder){}
    public record AmenityWrite(@NotBlank @Size(max=100) String name,@Min(0) int sortOrder){}
    public record BedWrite(@NotBlank String bedType,@NotBlank String size,@Min(1) @Max(20) int count,@NotBlank @Size(max=2048) String illustrationUrl){}
    public record UnitWrite(@NotBlank @Size(max=30) String roomNumber){}
    public record BlockWrite(@NotNull LocalDate startDate,@NotNull LocalDate endDate,@NotBlank @Size(max=240) String reason){}
    public record PolicyWrite(@Min(0) int minimumDaysBefore,@DecimalMin("0") @DecimalMax("100") BigDecimal refundPercent,@DecimalMin("0") BigDecimal retainedDeposit,@NotNull LocalDate effectiveFrom,boolean active){}
    public record PeakSeasonWrite(@NotBlank @Size(max=100) String name,@NotNull LocalDate startDate,@NotNull LocalDate endDate,@Min(0) int minimumDaysBefore,@NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal refundPercent,@NotNull @DecimalMin("0") BigDecimal retainedDeposit,boolean active){}
    public record OperationalPolicyWrite(@Min(15) @Max(1440) int cashHoldMinutes,@Min(1) @Max(72) int passcodeReleaseHours,@NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal earlyCheckoutRefundPercent,@NotNull LocalTime hotelCheckInTime,@NotNull LocalTime hotelCheckOutTime){}
    public record ReschedulePolicyWrite(@Min(0) @Max(365) int minimumDaysBefore,@Min(0) @Max(10) int freeChanges){}
    public record AdminCancelWrite(@NotBlank @Size(max=500) String reason){}
    public record ManualRefundWrite(@NotBlank @Size(max=500) String reason){}
    public record RefundAdjustmentWrite(@NotNull @DecimalMin(value="0.01") BigDecimal amount,@NotBlank @Size(max=500) String reason){}
    public record TicketWrite(@Email @NotBlank @Size(max=254) String email,@NotBlank @Size(max=160) String subject,@NotBlank @Size(max=8000) String message,@Size(max=40) String bookingReference){}
    public record ReplyWrite(@NotBlank @Size(max=8000) String message){}
    public record TicketStatusWrite(@Pattern(regexp="OPEN|IN_PROGRESS|RESOLVED|CLOSED") String status,@Pattern(regexp="LOW|NORMAL|HIGH|URGENT") String priority,UUID assignedTo){}
}

package ph.luxestay.api.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import ph.luxestay.api.model.*;
import ph.luxestay.api.repository.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
public class PayMongoWebhookService {
    private final PayMongoGateway gateway;
    private final ObjectMapper mapper;
    private final PaymentWebhookEventRepository events;
    private final BookingRepository bookings;
    private final BookingPaymentRepository payments;
    private final BookingNotificationService notifications;
    private final AccessCredentialService accessCredentials;
    private final JdbcTemplate jdbc;
    private final RoomUnitRepository roomUnits;
    private final PaymentAuditLog paymentAudit;

    public PayMongoWebhookService(PayMongoGateway gateway, ObjectMapper mapper, PaymentWebhookEventRepository events,
                                  BookingRepository bookings, BookingPaymentRepository payments,
                                  BookingNotificationService notifications, AccessCredentialService accessCredentials, JdbcTemplate jdbc,RoomUnitRepository roomUnits, PaymentAuditLog paymentAudit) {
        this.gateway = gateway; this.mapper = mapper; this.events = events; this.bookings = bookings; this.payments = payments;
        this.notifications = notifications; this.accessCredentials = accessCredentials;
        this.jdbc=jdbc;this.roomUnits=roomUnits;this.paymentAudit=paymentAudit;
    }

    @Transactional
    public void accept(byte[] rawBody, String signature) {
        if (!gateway.hasWebhookSecret()) throw new PaymentWebhookException(503, "Payment webhook is not configured.");
        if (!gateway.verifySignature(rawBody, signature)) throw new PaymentWebhookException(401, "Invalid payment webhook signature.");
        JsonNode root;
        try { root = mapper.readTree(rawBody); }
        catch (IOException e) { throw new PaymentWebhookException(400, "Invalid webhook JSON."); }

        JsonNode envelope = root.path("data");
        JsonNode attributes = envelope.path("attributes");
        String eventId = firstText(envelope.path("id"), root.path("id"));
        String eventType = firstText(attributes.path("type"), envelope.path("type"));
        if (eventId == null || eventId.isBlank() || eventType == null || eventType.isBlank())
            throw new PaymentWebhookException(400, "Webhook event id or type is missing.");
        if (!gateway.hasKnownMode()) throw new PaymentWebhookException(503, "Payment API mode is not configured.");
        JsonNode liveMode = attributes.path("livemode");
        if (!liveMode.isBoolean()) throw new PaymentWebhookException(400, "Webhook is missing its test/live mode.");
        if (!gateway.isExpectedMode(liveMode.booleanValue()))
            throw new PaymentWebhookException(401, "Webhook mode does not match the configured PayMongo API key.");

        if (events.insertIfAbsent(UUID.randomUUID(), eventId, eventType) == 0) return;
        if (eventType.equals("payment.refund.updated")) {
            applyRefundUpdate(attributes.path("data"), eventId);
            events.setProcessed(eventId);
            return;
        }
        if (!eventType.equals("checkout_session.payment.paid")) {
            events.setProcessed(eventId);
            return;
        }

        JsonNode session = attributes.path("data").isObject() ? attributes.path("data") : envelope.path("data");
        JsonNode sessionAttributes = session.path("attributes");
        String sessionId = firstText(session.path("id"), null);
        String reference = firstText(sessionAttributes.path("reference_number"), null);
        if (sessionId == null || reference == null) throw new PaymentWebhookException(400, "Paid checkout session is missing its reference.");

        JsonNode paid = findPaidPayment(sessionAttributes.path("payments"));
        if (paid == null) paid = findPaidPayment(sessionAttributes.path("payment_intent").path("payments"));
        if (paid == null) throw new PaymentWebhookException(400, "Paid event does not contain a paid payment.");
        JsonNode paidAttributes = paid.has("attributes") ? paid.path("attributes") : paid;
        String paymentId = firstText(paid.path("id"), paidAttributes.path("id"));
        String currency = paidAttributes.path("currency").asText("");
        long amountCents = paidAttributes.path("amount").asLong(-1);
        if (paymentId == null || amountCents < 0) throw new PaymentWebhookException(400, "Paid payment details are incomplete.");

        applyPaidSession(reference, sessionId, sessionAttributes.path("checkout_url").asText(null), paymentId, currency, amountCents, eventId);
        events.setProcessed(eventId);
    }

    @Transactional
    public void reconcilePaidSession(JsonNode response) {
        JsonNode session = response.path("data");
        JsonNode attributes = session.path("attributes");
        String sessionId = firstText(session.path("id"), null);
        String reference = firstText(attributes.path("reference_number"), null);
        JsonNode paid = findPaidPayment(attributes.path("payments"));
        if (paid == null) paid = findPaidPayment(attributes.path("payment_intent").path("payments"));
        if (sessionId == null || reference == null || paid == null) return;
        JsonNode paidAttributes = paid.has("attributes") ? paid.path("attributes") : paid;
        String paymentId = firstText(paid.path("id"), paidAttributes.path("id"));
        String currency = paidAttributes.path("currency").asText("");
        long amount = paidAttributes.path("amount").asLong(-1);
        if (paymentId != null && amount >= 0)
            applyPaidSession(reference, sessionId, attributes.path("checkout_url").asText(null), paymentId, currency, amount, null);
    }

    private void applyPaidSession(String reference, String sessionId, String checkoutUrl, String providerPaymentId,
                                 String currency, long amountCents, String providerEventId) {
        if(reference.startsWith("LXS-RS-")){applyPaidReschedule(reference,sessionId,providerPaymentId,currency,amountCents,providerEventId);return;}
        Booking booking = bookings.lockByReference(reference).orElse(null);
        if (booking == null) return;
        BookingPayment payment = payments.findByBooking_Id(booking.getId()).orElseThrow();
        if (!"PAYMONGO".equals(payment.getProvider())) return;
        if (payment.getStatus() == PaymentStatus.PAID || payment.getStatus() == PaymentStatus.PARTIALLY_REFUNDED || payment.getStatus() == PaymentStatus.REFUNDED) return;
        payment.setCheckoutSession(sessionId, checkoutUrl);
        long expectedCents = payment.getAmount().movePointRight(2).longValueExact();
        if (!"PHP".equalsIgnoreCase(currency)) {
            payment.markRefundPending(providerPaymentId);
            if (booking.getStatus() == BookingStatus.PENDING) booking.expire();
            paymentAudit.record(booking.getId(), payment.getId(), "PAYMENT_REQUIRES_REFUND", "PAYMONGO",
                    providerEventId, providerPaymentId, BigDecimal.valueOf(amountCents, 2),
                    currency != null && currency.length() == 3 ? currency.toUpperCase(java.util.Locale.ROOT) : "UNK",
                    "manual_review_currency_mismatch");
            return;
        }
        if (amountCents != expectedCents) {
            BigDecimal capturedAmount = BigDecimal.valueOf(amountCents, 2);
            payment.setCapturedAmount(capturedAmount);
            if (booking.getStatus() == BookingStatus.PENDING) booking.expire();
            String auditEvent;
            if (capturedAmount.signum() > 0) {
                payment.markRefundPending(providerPaymentId);
                queueRefundForUnappliedPayment(booking,payment,providerPaymentId,capturedAmount);
                auditEvent = "PAYMENT_REQUIRES_REFUND";
            } else {
                payment.markFailed();
                auditEvent = "PAYMENT_REJECTED";
            }
            paymentAudit.record(booking.getId(), payment.getId(), auditEvent, "PAYMONGO",
                    providerEventId, providerPaymentId, capturedAmount, "amount_mismatch");
            return;
        }
        if (booking.getStatus() != BookingStatus.PENDING || payment.getStatus() != PaymentStatus.PENDING) {
            payment.markRefundPending(providerPaymentId);
            if (booking.getStatus() == BookingStatus.PENDING) booking.expire();
            queueRefundForUnappliedPayment(booking,payment,providerPaymentId,BigDecimal.valueOf(amountCents, 2));
            paymentAudit.record(booking.getId(), payment.getId(), "PAYMENT_REQUIRES_REFUND", "PAYMONGO",
                    providerEventId, providerPaymentId, BigDecimal.valueOf(amountCents, 2), "booking_not_pending");
            return;
        }
        payment.markPaid(providerPaymentId);
        booking.confirm();
        paymentAudit.record(booking.getId(), payment.getId(), "PAYMENT_CONFIRMED", "PAYMONGO",
                providerEventId, providerPaymentId, BigDecimal.valueOf(amountCents, 2), null);
        notifications.enqueueConfirmation(booking);
        accessCredentials.createForConfirmedBooking(booking);
    }

    private void applyPaidReschedule(String reference,String sessionId,String providerPaymentId,String currency,long amountCents,String providerEventId){
        UUID adjustmentId;try{adjustmentId=UUID.fromString(reference.substring("LXS-RS-".length()));}catch(IllegalArgumentException ex){return;}
        var initial=jdbc.query("select booking_id from reschedule_adjustment where id=?",rs->rs.next()?rs.getObject(1,UUID.class):null,adjustmentId);if(initial==null)return;
        Booking booking=bookings.lockById(initial).orElse(null);if(booking==null)return;
        BookingPayment payment=payments.findByBooking_Id(booking.getId()).orElseThrow();
        var rows=jdbc.query("select status,provider_checkout_session_id,proposed_check_in,proposed_check_out,previous_check_in,previous_check_out,old_total,proposed_total,amount_due,actor_user_id,room_unit_id,provider_payment_id from reschedule_adjustment where id=? for update",
                (rs,n)->new ReschedulePayment(rs.getString(1),rs.getString(2),rs.getObject(3,java.time.LocalDate.class),rs.getObject(4,java.time.LocalDate.class),rs.getObject(5,java.time.LocalDate.class),rs.getObject(6,java.time.LocalDate.class),rs.getBigDecimal(7),rs.getBigDecimal(8),rs.getBigDecimal(9),rs.getObject(10,UUID.class),rs.getObject(11,UUID.class),rs.getString(12)),adjustmentId);
        if(rows.isEmpty())return;ReschedulePayment change=rows.get(0);
        if(change.providerPaymentId!=null&&change.providerPaymentId.equals(providerPaymentId))return;
        if(!"PHP".equalsIgnoreCase(currency)||amountCents<=0){jdbc.update("update reschedule_adjustment set status='FAILED',provider_payment_id=?,updated_at=now() where id=?",providerPaymentId,adjustmentId);paymentAudit.record(booking.getId(),payment.getId(),"RESCHEDULE_PAYMENT_REJECTED","PAYMONGO",providerEventId,providerPaymentId,amountCents>=0?BigDecimal.valueOf(amountCents,2):null,currency!=null&&currency.length()==3?currency.toUpperCase(java.util.Locale.ROOT):"UNK","PHP".equalsIgnoreCase(currency)?"zero_amount":"manual_review_currency_mismatch");return;}
        BigDecimal captured=BigDecimal.valueOf(amountCents,2);
        boolean validAmount=captured.compareTo(change.amountDue)==0&&change.checkoutSessionId!=null&&change.checkoutSessionId.equals(sessionId);
        if(change.status.equals("PENDING")&&validAmount){
            roomUnits.lockActiveUnitsForRoom(booking.getRoomUnit().getRoom().getId());
            boolean sameOriginalDates=booking.getCheckIn().equals(change.previousCheckIn)&&booking.getCheckOut().equals(change.previousCheckOut);
            boolean overlapping=bookings.hasOverlappingBookingExcept(booking.getId(),change.roomUnitId,List.of(BookingStatus.PENDING,BookingStatus.CONFIRMED,BookingStatus.RESCHEDULED),change.proposedCheckIn,change.proposedCheckOut);
            boolean blocked=jdbc.queryForObject("select exists(select 1 from blocked_date where room_unit_id=? and start_date<? and end_date>?)",Boolean.class,change.roomUnitId,change.proposedCheckOut,change.proposedCheckIn);
            Long anotherHold=jdbc.queryForObject("select count(*) from reschedule_adjustment where id<>? and room_unit_id=? and status='PENDING' and proposed_check_in<? and proposed_check_out>?",Long.class,adjustmentId,change.roomUnitId,change.proposedCheckOut,change.proposedCheckIn);
            if(sameOriginalDates&&!overlapping&&!blocked&&(anotherHold==null||anotherHold==0)&&(booking.getStatus()==BookingStatus.CONFIRMED||booking.getStatus()==BookingStatus.RESCHEDULED)){
                payment.addCapturedAmount(captured);booking.reschedule(change.proposedCheckIn,change.proposedCheckOut,change.proposedTotal);
                paymentAudit.record(booking.getId(),payment.getId(),"RESCHEDULE_PAYMENT_CONFIRMED","PAYMONGO",providerEventId,providerPaymentId,captured,null);
                jdbc.update("insert into reschedule_history(id,booking_id,previous_check_in,previous_check_out,new_check_in,new_check_out,old_total,new_total,price_delta,actor_user_id) values(?,?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),booking.getId(),change.previousCheckIn,change.previousCheckOut,change.proposedCheckIn,change.proposedCheckOut,change.oldTotal,change.proposedTotal,captured,change.actorUserId);
                jdbc.update("update reschedule_adjustment set status='PAID',provider_payment_id=?,updated_at=now() where id=?",providerPaymentId,adjustmentId);
                jdbc.update("update notification set delivery_status='CANCELLED',updated_at=now(),last_error_code='booking_rescheduled' where booking_id=? and template='ACCESS_CODE' and delivery_status in ('PENDING','PROCESSING')",booking.getId());
                accessCredentials.rotateForReschedule(booking);notifications.enqueueReschedule(booking);return;
            }
        }
        payment.addCapturedAmount(captured);queueAdjustmentRefund(booking,adjustmentId,providerPaymentId,captured,change.status.equals("PENDING")?"Unavailable or stale reschedule payment":"Late reschedule payment");
        paymentAudit.record(booking.getId(),payment.getId(),"RESCHEDULE_PAYMENT_REQUIRES_REFUND","PAYMONGO",providerEventId,providerPaymentId,captured,"stale_or_unavailable_adjustment");
        jdbc.update("update reschedule_adjustment set status='REFUND_PENDING',provider_payment_id=?,updated_at=now() where id=?",providerPaymentId,adjustmentId);
    }

    private void queueAdjustmentRefund(Booking booking,UUID adjustmentId,String providerPaymentId,BigDecimal captured,String reason){
        UUID paymentId=jdbc.queryForObject("select id from booking_payment where booking_id=?",UUID.class,booking.getId());UUID refundId=UUID.randomUUID();
        jdbc.update("insert into refund(id,booking_id,payment_id,amount,reason,idempotency_key,provider_payment_id) values(?,?,?,?,?,?,?) on conflict(idempotency_key) do nothing",refundId,booking.getId(),paymentId,captured,reason,"reschedule-refund-"+providerPaymentId,providerPaymentId);
    }

    private record ReschedulePayment(String status,String checkoutSessionId,java.time.LocalDate proposedCheckIn,java.time.LocalDate proposedCheckOut,java.time.LocalDate previousCheckIn,java.time.LocalDate previousCheckOut,BigDecimal oldTotal,BigDecimal proposedTotal,BigDecimal amountDue,UUID actorUserId,UUID roomUnitId,String providerPaymentId){}

    private void queueRefundForUnappliedPayment(Booking booking,BookingPayment payment,String providerPaymentId,BigDecimal capturedAmount) {
        UUID paymentId=jdbc.queryForObject("select id from booking_payment where booking_id=?",UUID.class,booking.getId());
        UUID refundId=UUID.randomUUID();
        jdbc.update("insert into refund(id,booking_id,payment_id,amount,reason,idempotency_key,provider_payment_id) values(?,?,?,?,?,?,?) on conflict(idempotency_key) do nothing",
                refundId,booking.getId(),paymentId,capturedAmount,"Late or mismatched payment", "late-payment-"+providerPaymentId,providerPaymentId);
    }

    private void applyRefundUpdate(JsonNode resource, String providerEventId) {
        JsonNode attributes=resource.path("attributes");
        String refundId=resource.path("id").asText(null),paymentId=attributes.path("payment_id").asText(null),status=attributes.path("status").asText("");
        long cents=attributes.path("amount").asLong(-1);
        if(paymentId==null||cents<=0||!"PHP".equalsIgnoreCase(attributes.path("currency").asText("")))return;
        var candidates=jdbc.query("select r.id,r.booking_id,r.payment_id,r.amount,coalesce(r.provider_payment_id,p.provider_payment_id) as provider_payment_id from refund r join booking_payment p on p.id=r.payment_id where (r.provider_refund_id=? or (coalesce(r.provider_payment_id,p.provider_payment_id)=? and r.status='PROCESSING' and r.amount=?)) order by r.created_at limit 1 for update of r",
                (rs,n)->new RefundRow(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),rs.getBigDecimal(4),rs.getString(5)),refundId,paymentId,java.math.BigDecimal.valueOf(cents,2));
        if(candidates.isEmpty())return;
        RefundRow row=candidates.get(0);
        if(row.amount.movePointRight(2).longValueExact()!=cents)return;
        if(refundId!=null)jdbc.update("update refund set provider_refund_id=coalesce(provider_refund_id,?),updated_at=now() where id=?",refundId,row.id);
        if("succeeded".equalsIgnoreCase(status)){
            jdbc.update("update refund set status='SUCCEEDED',completed_at=now(),updated_at=now(),last_error_code=null where id=?",row.id);
            jdbc.update("update reschedule_adjustment set status='REFUNDED',updated_at=now() where provider_payment_id=? and status='REFUND_PENDING'",row.providerPaymentId);
            BookingPayment payment=payments.findById(row.paymentId).orElse(null);
            if(payment!=null){
                BigDecimal refunded=jdbc.queryForObject("select coalesce(sum(amount),0) from refund where payment_id=? and status='SUCCEEDED'",BigDecimal.class,row.paymentId);
                if(refunded.compareTo(payment.getAmount())>=0)payment.markRefunded();else payment.markPartiallyRefunded();
                paymentAudit.record(row.bookingId, row.paymentId, "REFUND_CONFIRMED", "PAYMONGO", providerEventId,
                        refundId, row.amount, null);
            }
            bookings.findById(row.bookingId).ifPresent(notifications::enqueueRefund);
        }else if("failed".equalsIgnoreCase(status)){
            jdbc.update("update refund set status='FAILED',updated_at=now(),last_error_code='provider_failed' where id=?",row.id);
            BookingPayment payment=payments.findById(row.paymentId).orElse(null);
            if(payment!=null){Long successes=jdbc.queryForObject("select count(*) from refund where payment_id=? and status='SUCCEEDED'",Long.class,row.paymentId);if(successes!=null&&successes>0)payment.markPartiallyRefunded();else payment.restoreAfterFailedRefund();paymentAudit.record(row.bookingId,row.paymentId,"REFUND_FAILED","PAYMONGO",providerEventId,refundId,row.amount,"provider_failed");}
        }
    }

    private static JsonNode findPaidPayment(JsonNode payments) {
        if (!payments.isArray()) return null;
        for (JsonNode item : payments) {
            JsonNode attributes = item.has("attributes") ? item.path("attributes") : item;
            if ("paid".equalsIgnoreCase(attributes.path("status").asText())) return item;
        }
        return null;
    }

    private static String firstText(JsonNode first, JsonNode second) {
        String value = first == null || first.isMissingNode() || first.isNull() ? null : first.asText(null);
        if (value != null && !value.isBlank()) return value;
        value = second == null || second.isMissingNode() || second.isNull() ? null : second.asText(null);
        return value == null || value.isBlank() ? null : value;
    }
    private record RefundRow(UUID id,UUID bookingId,UUID paymentId,java.math.BigDecimal amount,String providerPaymentId){}
}

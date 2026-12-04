package ph.luxestay.api.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import ph.luxestay.api.service.NotFoundException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/staff/check-ins")
public class StaffCheckInController {
    private static final ZoneId HOTEL_ZONE = ZoneId.of("Asia/Manila");
    private static final List<String> DOCUMENT_TYPES = List.of("GOVERNMENT_ID", "PASSPORT", "DRIVER_LICENSE", "OTHER");
    private final JdbcTemplate jdbc;

    public StaffCheckInController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/arrivals")
    public List<Map<String, Object>> arrivals() {
        return jdbc.queryForList("""
                select b.reference,b.guest_name,b.guest_phone,b.room_name_snapshot,ru.room_number,b.check_in,b.check_out,
                       p.status as payment_status,c.id_document_type,c.identity_verified_at,c.checked_in_at
                from booking b join booking_payment p on p.booking_id=b.id join room_unit ru on ru.id=b.room_unit_id
                left join booking_check_in c on c.booking_id=b.id
                where b.status in ('CONFIRMED','RESCHEDULED') and p.status in ('PAID','PARTIALLY_REFUNDED')
                  and b.check_in <= (now() at time zone 'Asia/Manila')::date
                  and b.check_out > (now() at time zone 'Asia/Manila')::date
                order by c.checked_in_at nulls first,b.check_in,b.reference limit 100
                """);
    }

    @PostMapping("/{reference}")
    @Transactional
    public Map<String, Object> checkIn(@PathVariable String reference, @Valid @RequestBody CheckInWrite body,
            @AuthenticationPrincipal Jwt jwt) {
        if (!Boolean.TRUE.equals(body.identityConfirmed()))
            throw new IllegalArgumentException("Confirm that you inspected the guest's original ID and matched the name to the reservation.");
        if (!DOCUMENT_TYPES.contains(body.documentType()))
            throw new IllegalArgumentException("Choose a supported ID document type.");

        var matches = jdbc.query("""
                select b.id,b.status,p.status as payment_status,b.check_in,b.check_out
                from booking b join booking_payment p on p.booking_id=b.id
                where b.reference=? for update of b
                """, (rs, n) -> new BookingRow(rs.getObject("id", UUID.class), rs.getString("status"),
                rs.getString("payment_status"), rs.getObject("check_in", LocalDate.class), rs.getObject("check_out", LocalDate.class)), reference);
        if (matches.isEmpty()) throw new NotFoundException("BOOKING_NOT_FOUND", "Booking could not be found.");
        BookingRow booking = matches.get(0);
        if (!(booking.status.equals("CONFIRMED") || booking.status.equals("RESCHEDULED"))
                || !(booking.paymentStatus.equals("PAID") || booking.paymentStatus.equals("PARTIALLY_REFUNDED")))
            throw new IllegalArgumentException("Only a confirmed, paid booking can be checked in.");
        LocalDate today = LocalDate.now(HOTEL_ZONE);
        if (today.isBefore(booking.checkIn) || !today.isBefore(booking.checkOut))
            throw new IllegalArgumentException("Check-in can be recorded only during the booked stay dates in Asia/Manila.");

        int inserted = jdbc.update("""
                insert into booking_check_in(booking_id,id_document_type,identity_verified_at,identity_verified_by,checked_in_at)
                values(?,?,now(),?,now()) on conflict(booking_id) do nothing
                """, booking.id, body.documentType(), UUID.fromString(jwt.getSubject()));
        if (inserted == 1) {
            jdbc.update("insert into admin_audit_log(actor_user_id,action,entity_type,entity_id,details) values(?,?,?,?,cast(? as jsonb))",
                    UUID.fromString(jwt.getSubject()), "GUEST_CHECKED_IN", "booking", booking.id.toString(),
                    "{\"reference\":\"" + reference + "\",\"documentType\":\"" + body.documentType() + "\"}");
        }
        return Map.of("reference", reference, "checkedIn", true, "alreadyCheckedIn", inserted == 0,
                "message", inserted == 1 ? "ID verification recorded and guest checked in." : "Guest was already checked in.");
    }

    public record CheckInWrite(@NotBlank String documentType, Boolean identityConfirmed) {}
    private record BookingRow(UUID id, String status, String paymentStatus, LocalDate checkIn, LocalDate checkOut) {}
}

package ph.luxestay.api.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import ph.luxestay.api.service.AccessCredentialService;
import ph.luxestay.api.service.NotFoundException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/staff/access-codes")
public class StaffAccessCodeController {
    private final JdbcTemplate jdbc;
    private final AccessCredentialService credentials;
    private final boolean enabled;

    public StaffAccessCodeController(JdbcTemplate jdbc, AccessCredentialService credentials,
            @Value("${app.access.enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.credentials = credentials;
        this.enabled = enabled;
    }

    @GetMapping("/pending")
    public List<Map<String, Object>> pending() {
        return jdbc.queryForList("select b.reference,b.guest_name,b.room_name_snapshot,ru.room_number,b.check_in,b.check_out,c.release_at,c.valid_from,c.expires_at " +
                "from access_credential c join booking b on b.id=c.booking_id join booking_payment p on p.booking_id=b.id " +
                "join room_unit ru on ru.id=b.room_unit_id where c.provisioned_at is null and c.revoked_at is null " +
                "and c.release_at<=now() and c.expires_at>now() and b.status in ('CONFIRMED','RESCHEDULED') " +
                "and p.status in ('PAID','PARTIALLY_REFUNDED') and not exists(select 1 from physical_lock_action a where a.booking_id=b.id and a.status='PENDING') " +
                "order by c.release_at limit 100");
    }

    @GetMapping("/physical-actions")
    public List<Map<String, Object>> physicalActions() {
        return jdbc.queryForList("select a.id,b.reference,a.action_type,a.reason,a.room_number_snapshot,a.valid_from,a.previous_expires_at,a.target_expires_at,a.created_at " +
                "from physical_lock_action a join booking b on b.id=a.booking_id where a.status='PENDING' order by a.created_at limit 100");
    }

    @GetMapping("/physical-actions/{actionId}")
    @Transactional
    public Map<String, Object> revealPhysicalAction(@PathVariable UUID actionId, @AuthenticationPrincipal Jwt jwt) {
        if (!credentials.canDecrypt()) throw new IllegalStateException("Configure ROOM_ACCESS_ENCRYPTION_KEY to retrieve the encrypted code for this lock task.");
        var rows = jdbc.query("select a.booking_id,b.reference,a.action_type,a.reason,a.room_number_snapshot,a.encrypted_passcode,a.valid_from,a.previous_expires_at,a.target_expires_at " +
                "from physical_lock_action a join booking b on b.id=a.booking_id where a.id=? and a.status='PENDING' and a.encrypted_passcode is not null",
                (rs, n) -> new PhysicalAction(rs.getString("reference"), rs.getString("action_type"), rs.getString("reason"), rs.getString("room_number_snapshot"), rs.getString("encrypted_passcode"), rs.getTimestamp("valid_from").toInstant().toString(), rs.getTimestamp("previous_expires_at").toInstant().toString(), rs.getTimestamp("target_expires_at") == null ? null : rs.getTimestamp("target_expires_at").toInstant().toString()), actionId);
        if (rows.isEmpty()) throw new NotFoundException("LOCK_ACTION_NOT_FOUND", "The pending physical lock action could not be found.");
        PhysicalAction action = rows.get(0);
        audit(jwt, "PHYSICAL_LOCK_ACTION_CODE_VIEWED", actionId, action.reference);
        return Map.of("id", actionId, "reference", action.reference, "actionType", action.actionType, "reason", action.reason, "roomNumber", action.roomNumber, "validFrom", action.validFrom, "previousExpiresAt", action.previousExpiresAt, "targetExpiresAt", action.targetExpiresAt == null ? "" : action.targetExpiresAt, "accessCode", credentials.decrypt(action.encryptedCode));
    }

    @PostMapping("/physical-actions/{actionId}/completed")
    @Transactional
    public Map<String, Object> completePhysicalAction(@PathVariable UUID actionId, @AuthenticationPrincipal Jwt jwt) {
        var refs = jdbc.query("select b.reference from physical_lock_action a join booking b on b.id=a.booking_id where a.id=? and a.status='PENDING'", (rs, n) -> rs.getString(1), actionId);
        if (refs.isEmpty()) throw new NotFoundException("LOCK_ACTION_NOT_FOUND", "The pending physical lock action could not be found.");
        int changed = jdbc.update("update physical_lock_action set status='COMPLETED',completed_at=now(),encrypted_passcode=null where id=? and status='PENDING'", actionId);
        if (changed != 1) throw new NotFoundException("LOCK_ACTION_NOT_FOUND", "The pending physical lock action could not be found.");
        audit(jwt, "PHYSICAL_LOCK_ACTION_COMPLETED", actionId, refs.get(0));
        return Map.of("message", "Physical lock action marked complete.");
    }

    @GetMapping("/{reference}")
    @Transactional
    public Map<String, Object> reveal(@PathVariable String reference, @AuthenticationPrincipal Jwt jwt) {
        if (!enabled) throw new IllegalStateException("Access code generation is disabled. Configure APP_ACCESS_ENABLED and ROOM_ACCESS_ENCRYPTION_KEY.");
        var rows = jdbc.query("select c.id,c.encrypted_passcode,ru.room_number,b.check_in,b.check_out,c.valid_from,c.expires_at from access_credential c " +
                "join booking b on b.id=c.booking_id join booking_payment p on p.booking_id=b.id join room_unit ru on ru.id=b.room_unit_id " +
                "where b.reference=? and c.release_at<=now() and c.expires_at>now() and c.revoked_at is null " +
                "and b.status in ('CONFIRMED','RESCHEDULED') and p.status in ('PAID','PARTIALLY_REFUNDED') " +
                "and not exists(select 1 from physical_lock_action a where a.booking_id=b.id and a.status='PENDING')",
                (rs, n) -> new CodeRow(rs.getObject("id", UUID.class), rs.getString("encrypted_passcode"), rs.getString("room_number"), rs.getDate("check_in").toLocalDate().toString(), rs.getDate("check_out").toLocalDate().toString(), rs.getTimestamp("valid_from").toInstant().toString(), rs.getTimestamp("expires_at").toInstant().toString()), reference);
        if (rows.isEmpty()) throw new NotFoundException("ACCESS_CODE_NOT_READY", "No active paid booking code is available in its provisioning window.");
        CodeRow row = rows.get(0);
        audit(jwt, "ACCESS_CODE_VIEWED_FOR_PROVISIONING", row.id, reference);
        return Map.of("reference", reference, "roomNumber", row.roomNumber, "checkIn", row.checkIn, "checkOut", row.checkOut, "validFrom", row.validFrom, "expiresAt", row.expiresAt, "accessCode", credentials.decrypt(row.encryptedCode));
    }

    @PostMapping("/{reference}/provisioned")
    @Transactional
    public Map<String, Object> markProvisioned(@PathVariable String reference, @AuthenticationPrincipal Jwt jwt) {
        var rows = jdbc.query("select c.id,b.id booking_id from access_credential c join booking b on b.id=c.booking_id " +
                "join booking_payment p on p.booking_id=b.id where b.reference=? and c.provisioned_at is null " +
                "and c.revoked_at is null and c.release_at<=now() and c.expires_at>now() " +
                "and b.status in ('CONFIRMED','RESCHEDULED') and p.status in ('PAID','PARTIALLY_REFUNDED') " +
                "and not exists(select 1 from physical_lock_action a where a.booking_id=b.id and a.status='PENDING') for update of c",
                (rs, n) -> new UUID[]{rs.getObject("id", UUID.class), rs.getObject("booking_id", UUID.class)}, reference);
        if (rows.isEmpty()) throw new NotFoundException("ACCESS_CODE_NOT_READY", "No unprovisioned paid booking code is available in its provisioning window.");
        UUID credentialId = rows.get(0)[0];
        jdbc.update("update access_credential set provisioned_at=now() where id=? and provisioned_at is null", credentialId);
        audit(jwt, "ACCESS_CODE_MANUALLY_PROVISIONED", credentialId, reference);
        return Map.of("message", "Room code marked as set on the door lock. Customer delivery will begin shortly.");
    }

    private void audit(Jwt jwt, String action, UUID credentialId, String reference) {
        jdbc.update("insert into admin_audit_log(actor_user_id,action,entity_type,entity_id,details) values(?,?,?,?,cast(? as jsonb))",
                UUID.fromString(jwt.getSubject()), action, "access_credential", credentialId.toString(), "{\"bookingReference\":\"" + reference + "\"}");
    }

    private record CodeRow(UUID id, String encryptedCode, String roomNumber, String checkIn, String checkOut, String validFrom, String expiresAt) {}
    private record PhysicalAction(String reference, String actionType, String reason, String roomNumber, String encryptedCode, String validFrom, String previousExpiresAt, String targetExpiresAt) {}
}

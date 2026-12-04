package ph.luxestay.api.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;
import static ph.luxestay.api.util.SqlTimestamps.utc;

@Service
public class PhysicalLockActionService {
    private final JdbcTemplate jdbc;

    public PhysicalLockActionService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void queueRemoval(UUID bookingId, String reason) {
        jdbc.update("""
                insert into physical_lock_action(id,booking_id,action_type,room_number_snapshot,encrypted_passcode,reason,valid_from,previous_expires_at)
                select ?,c.booking_id,'REMOVE_CODE',ru.room_number,c.encrypted_passcode,?,c.valid_from,c.expires_at
                from access_credential c join booking b on b.id=c.booking_id join room_unit ru on ru.id=b.room_unit_id
                where c.booking_id=? and c.provisioned_at is not null and c.revoked_at is null
                """, UUID.randomUUID(), reason, bookingId);
    }

    public void queueExpiryUpdate(UUID bookingId, Instant targetExpiresAt) {
        jdbc.update("""
                insert into physical_lock_action(id,booking_id,action_type,room_number_snapshot,encrypted_passcode,reason,valid_from,previous_expires_at,target_expires_at)
                select ?,c.booking_id,'UPDATE_EXPIRY',ru.room_number,c.encrypted_passcode,'EARLY_CHECKOUT',c.valid_from,c.expires_at,?
                from access_credential c join booking b on b.id=c.booking_id join room_unit ru on ru.id=b.room_unit_id
                where c.booking_id=? and c.provisioned_at is not null and c.revoked_at is null and c.expires_at>?
                """, UUID.randomUUID(), utc(targetExpiresAt), bookingId, utc(targetExpiresAt));
    }
}

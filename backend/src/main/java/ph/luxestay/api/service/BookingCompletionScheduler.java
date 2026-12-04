package ph.luxestay.api.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Component
public class BookingCompletionScheduler {
    private final JdbcTemplate jdbc;
    private final PhysicalLockActionService physicalLockActions;

    public BookingCompletionScheduler(JdbcTemplate jdbc, PhysicalLockActionService physicalLockActions) {
        this.jdbc = jdbc;
        this.physicalLockActions = physicalLockActions;
    }

    @Scheduled(fixedDelayString = "${app.booking.completion-poll-ms:60000}")
    @Transactional
    public void completeDueStays() {
        List<UUID> due = jdbc.query("""
                select b.id
                from booking b cross join operational_policy p
                where b.status in ('CONFIRMED','RESCHEDULED')
                  and ((b.check_out + p.hotel_check_out_time) at time zone 'Asia/Manila') <= now()
                order by b.check_out,b.id limit 100 for update of b skip locked
                """, (rs, row) -> rs.getObject(1, UUID.class));
        for (UUID bookingId : due) {
            physicalLockActions.queueRemoval(bookingId, "STAY_COMPLETED");
            jdbc.update("update access_credential set revoked_at=now() where booking_id=? and revoked_at is null", bookingId);
            jdbc.update("update booking set status='COMPLETED',updated_at=now() where id=? and status in ('CONFIRMED','RESCHEDULED')", bookingId);
        }
    }
}

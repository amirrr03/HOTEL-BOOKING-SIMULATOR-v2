package ph.luxestay.api.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class CustomerNotificationService {
    private final JdbcTemplate jdbc;

    public CustomerNotificationService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(readOnly = true)
    public List<NotificationView> list(UUID userId) {
        return jdbc.query("""
                select id,booking_id,template,title,message,created_at,read_at
                from customer_notification where user_id=? order by created_at desc limit 100
                """, (rs, row) -> new NotificationView(rs.getObject("id", UUID.class),
                rs.getObject("booking_id", UUID.class), rs.getString("template"), rs.getString("title"),
                rs.getString("message"), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("read_at") == null ? null : rs.getTimestamp("read_at").toInstant()), userId);
    }

    @Transactional
    public void markRead(UUID userId, UUID notificationId) {
        int changed = jdbc.update("update customer_notification set read_at=coalesce(read_at,now()) where id=? and user_id=?",
                notificationId, userId);
        if (changed == 0) throw new NotFoundException("NOTIFICATION_NOT_FOUND", "Notification could not be found.");
    }

    public record NotificationView(UUID id, UUID bookingId, String template, String title, String message,
                                   Instant createdAt, Instant readAt) {}
}

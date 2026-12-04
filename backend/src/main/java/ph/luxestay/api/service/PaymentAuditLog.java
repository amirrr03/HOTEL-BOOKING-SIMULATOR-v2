package ph.luxestay.api.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.UUID;

/** Persists minimal, immutable payment state-change records without guest PII or secrets. */
@Service
public class PaymentAuditLog {
    private final JdbcTemplate jdbc;

    public PaymentAuditLog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(UUID bookingId, UUID paymentId, String eventType, String actorType,
                       String providerEventId, String providerObjectId, BigDecimal amount, String detailCode) {
        record(bookingId, paymentId, eventType, actorType, providerEventId, providerObjectId, amount, "PHP", detailCode);
    }

    public void record(UUID bookingId, UUID paymentId, String eventType, String actorType,
                       String providerEventId, String providerObjectId, BigDecimal amount,
                       String currency, String detailCode) {
        jdbc.update("""
                INSERT INTO payment_audit_log
                    (id, booking_id, payment_id, event_type, actor_type, provider_event_id,
                     provider_object_id, amount, currency, detail_code)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """, UUID.randomUUID(), bookingId, paymentId, eventType, actorType,
                providerEventId, providerObjectId, amount, currency, detailCode);
    }
}

package ph.luxestay.api.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_webhook_event")
public class PaymentWebhookEvent {
    @Id private UUID id = UUID.randomUUID();
    @Column(name = "provider_event_id", nullable = false, unique = true, length = 120) private String providerEventId;
    @Column(name = "event_type", nullable = false, length = 120) private String eventType;
    @Column(name = "received_at", nullable = false, updatable = false) private Instant receivedAt = Instant.now();
    @Column(name = "processed_at") private Instant processedAt;
    protected PaymentWebhookEvent() {}
    public PaymentWebhookEvent(String providerEventId, String eventType) { this.providerEventId = providerEventId; this.eventType = eventType; }
    public void markProcessed() { processedAt = Instant.now(); }
}

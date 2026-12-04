package ph.luxestay.api.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ph.luxestay.api.model.PaymentWebhookEvent;
import java.util.UUID;

public interface PaymentWebhookEventRepository extends JpaRepository<PaymentWebhookEvent, UUID> {
    @Modifying
    @Query(value = "INSERT INTO payment_webhook_event (id, provider_event_id, event_type, received_at) VALUES (:id, :eventId, :eventType, now()) ON CONFLICT (provider_event_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("eventId") String eventId, @Param("eventType") String eventType);

    @Modifying
    @Query(value = "UPDATE payment_webhook_event SET processed_at = now() WHERE provider_event_id = :eventId", nativeQuery = true)
    void setProcessed(@Param("eventId") String eventId);
}

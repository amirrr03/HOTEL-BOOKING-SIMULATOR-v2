package ph.luxestay.api.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PhysicalLockActionServiceTest {
    @Test
    void cancellationCleanupCopiesOnlyProvisionedUnrevokedCiphertext() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID bookingId = UUID.randomUUID();
        var service = new PhysicalLockActionService(jdbc);

        service.queueRemoval(bookingId, "CUSTOMER_CANCELLED");

        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), any(UUID.class), eq("CUSTOMER_CANCELLED"), eq(bookingId));
        assertTrue(sql.getValue().contains("c.provisioned_at is not null"));
        assertTrue(sql.getValue().contains("c.revoked_at is null"));
        assertTrue(sql.getValue().contains("c.encrypted_passcode"));
    }

    @Test
    void earlyCheckoutQueuesTheNewLockExpiryBeforeChangingTheCredential() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID bookingId = UUID.randomUUID();
        Instant target = Instant.parse("2026-11-30T16:00:00Z");
        var service = new PhysicalLockActionService(jdbc);

        service.queueExpiryUpdate(bookingId, target);

        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), any(UUID.class), eq(target), eq(bookingId), eq(target));
        assertTrue(sql.getValue().contains("'UPDATE_EXPIRY'"));
        assertTrue(sql.getValue().contains("c.expires_at>"));
    }
}

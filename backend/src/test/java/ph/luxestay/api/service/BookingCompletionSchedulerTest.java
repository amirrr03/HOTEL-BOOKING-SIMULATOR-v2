package ph.luxestay.api.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BookingCompletionSchedulerTest {
    @Test
    void completesDueStaysAtConfiguredHotelCheckoutTimeAndQueuesLockCleanup() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PhysicalLockActionService lockActions = mock(PhysicalLockActionService.class);
        UUID bookingId = UUID.randomUUID();
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<UUID>>any())).thenReturn(List.of(bookingId));

        new BookingCompletionScheduler(jdbc, lockActions).completeDueStays();

        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), org.mockito.ArgumentMatchers.<RowMapper<UUID>>any());
        assertTrue(sql.getValue().contains("hotel_check_out_time"));
        assertTrue(sql.getValue().contains("Asia/Manila"));
        verify(lockActions).queueRemoval(bookingId, "STAY_COMPLETED");
        verify(jdbc).update(contains("update access_credential"), eq(bookingId));
        verify(jdbc).update(contains("update booking set status='COMPLETED'"), eq(bookingId));
    }
}

package ph.luxestay.api.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AccountErasureServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final String EMAIL = "guest@example.com";
    private JdbcTemplate jdbc;
    private AccountErasureService service;

    @BeforeEach
    @SuppressWarnings({"unchecked", "rawtypes"})
    void setUp() throws Exception {
        jdbc = mock(JdbcTemplate.class);
        service = new AccountErasureService(jdbc);
        doAnswer(invocation -> {
            RowMapper<AccountErasureService.Account> mapper = invocation.getArgument(1);
            ResultSet row = mock(ResultSet.class);
            when(row.getString("email")).thenReturn(EMAIL);
            when(row.getString("phone")).thenReturn("+639171234567");
            when(row.getString("role")).thenReturn("CUSTOMER");
            return List.of(mapper.mapRow(row, 0));
        }).when(jdbc).query(contains("select email, phone, role from app_user"), any(RowMapper.class), eq(USER_ID));
    }

    @Test
    void refusesErasureWhileAReservationIsActive() {
        when(jdbc.queryForObject(contains("status in ('PENDING','CONFIRMED','RESCHEDULED')"), eq(Integer.class), eq(USER_ID), eq(EMAIL))).thenReturn(1);

        var error = assertThrows(ConflictException.class, () -> service.erase(USER_ID, EMAIL));

        assertEquals("ACCOUNT_HAS_OPEN_ITEMS", error.getCode());
        verify(jdbc, never()).update(eq("delete from app_user where id=?"), eq(USER_ID));
    }

    @Test
    void requiresExactAccountEmailBeforeErasure() {
        assertThrows(IllegalArgumentException.class, () -> service.erase(USER_ID, "someone-else@example.com"));
        verify(jdbc, never()).queryForObject(anyString(), eq(Integer.class), any(), any());
    }

    @Test
    void successfulErasureAnonymizesBookingsAndDeletesAccount() {
        var result = service.erase(USER_ID, " GUEST@example.com ");

        assertTrue(result.message().contains("without your contact details"));
        verify(jdbc).update(contains("update booking set customer_user_id=null"), anyString(), eq(USER_ID), eq(EMAIL));
        verify(jdbc).update("delete from app_user where id=?", USER_ID);
        verify(jdbc).update(contains("insert into privacy_erasure_log"), any(), anyInt(), anyInt(), anyInt(), anyInt());
    }
}

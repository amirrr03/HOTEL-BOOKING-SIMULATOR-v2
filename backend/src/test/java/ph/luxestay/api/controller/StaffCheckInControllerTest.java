package ph.luxestay.api.controller;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class StaffCheckInControllerTest {
    @Test
    void checkInRequiresStaffToConfirmOriginalIdAndNameMatchBeforeDatabaseChanges() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        var controller = new StaffCheckInController(jdbc);
        Jwt staff = Jwt.withTokenValue("test").header("alg", "none").subject(UUID.randomUUID().toString()).build();

        assertThrows(IllegalArgumentException.class,
                () -> controller.checkIn("LXS-TEST", new StaffCheckInController.CheckInWrite("GOVERNMENT_ID", false), staff));
        verifyNoInteractions(jdbc);
    }

    @Test
    void checkInRejectsUnsupportedIdCategoriesBeforeDatabaseChanges() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        var controller = new StaffCheckInController(jdbc);
        Jwt staff = Jwt.withTokenValue("test").header("alg", "none").subject(UUID.randomUUID().toString()).build();

        assertThrows(IllegalArgumentException.class,
                () -> controller.checkIn("LXS-TEST", new StaffCheckInController.CheckInWrite("ID_NUMBER", true), staff));
        verifyNoInteractions(jdbc);
    }
}

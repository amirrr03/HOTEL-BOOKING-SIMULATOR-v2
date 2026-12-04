package ph.luxestay.api.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HotelStayAccessWindowTest {
    private static final ZoneId CEBU = ZoneId.of("Asia/Manila");

    @Test
    void accessWindowUsesConfiguredLocalCheckInAndCheckOutTimes() {
        var window = HotelStayAccessWindow.calculate(LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-02"),
                LocalTime.of(15, 0), LocalTime.of(11, 0), 24, CEBU);

        assertEquals(Instant.parse("2026-11-30T07:00:00Z"), window.releaseAt());
        assertEquals(Instant.parse("2026-12-01T07:00:00Z"), window.validFrom());
        assertEquals(Instant.parse("2026-12-02T03:00:00Z"), window.expiresAt());
    }

    @Test
    void accessWindowRejectsAnInvalidHotelLocalWindow() {
        assertThrows(IllegalArgumentException.class, () -> HotelStayAccessWindow.calculate(
                LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-01"), LocalTime.NOON,
                LocalTime.of(11, 0), 24, CEBU));
    }
}

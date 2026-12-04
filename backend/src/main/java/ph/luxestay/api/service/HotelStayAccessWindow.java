package ph.luxestay.api.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

public final class HotelStayAccessWindow {
    private HotelStayAccessWindow() {}

    public static Window calculate(LocalDate checkIn, LocalDate checkOut, LocalTime checkInTime,
            LocalTime checkOutTime, int releaseHours, ZoneId hotelZone) {
        if (checkIn == null || checkOut == null || !checkOut.isAfter(checkIn))
            throw new IllegalArgumentException("Check-out date must follow check-in date.");
        if (checkInTime == null || checkOutTime == null || releaseHours < 1 || releaseHours > 72)
            throw new IllegalArgumentException("Hotel access times and release window are invalid.");
        Instant validFrom = checkIn.atTime(checkInTime).atZone(hotelZone).toInstant();
        Instant expiresAt = checkOut.atTime(checkOutTime).atZone(hotelZone).toInstant();
        if (!expiresAt.isAfter(validFrom)) throw new IllegalArgumentException("Hotel checkout must follow check-in for this stay.");
        return new Window(validFrom.minusSeconds(releaseHours * 3600L), validFrom, expiresAt);
    }

    public record Window(Instant releaseAt, Instant validFrom, Instant expiresAt) {}
}

package ph.luxestay.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record BookingStartResponse(
        String reference,
        String bookingStatus,
        String paymentStatus,
        String paymentMethod,
        String roomName,
        LocalDate checkIn,
        LocalDate checkOut,
        int guests,
        long nights,
        BigDecimal pricePerNight,
        BigDecimal totalAmount,
        Instant holdExpiresAt,
        String checkoutUrl,
        String statusAccessToken
) {}

package ph.luxestay.api.dto;
import java.math.BigDecimal;
import java.time.LocalDate;
public record BookingQuoteView(String roomSlug, String roomName, LocalDate checkIn, LocalDate checkOut,
                               int guests, long nights, BigDecimal pricePerNight, BigDecimal totalAmount,
                               boolean available) {}

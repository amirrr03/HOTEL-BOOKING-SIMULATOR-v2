package ph.luxestay.api.dto;

import jakarta.validation.constraints.*;
import ph.luxestay.api.model.PaymentMethod;
import java.time.LocalDate;
import java.math.BigDecimal;

public record BookingCreateRequest(
        @NotBlank @Size(max = 100) String roomSlug,
        @NotNull LocalDate checkIn,
        @NotNull LocalDate checkOut,
        @Min(1) @Max(20) int guests,
        @NotBlank @Size(max = 160) String guestName,
        @NotBlank @Email @Size(max = 254) String guestEmail,
        @NotBlank @Pattern(regexp = "^\\+?[0-9 ()-]{7,25}$") String guestPhone,
        @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal expectedTotal,
        @NotNull PaymentMethod paymentMethod,
        boolean privacyAccepted,
        boolean termsAccepted
) {}

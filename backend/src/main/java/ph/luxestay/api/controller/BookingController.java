package ph.luxestay.api.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import ph.luxestay.api.dto.BookingCreateRequest;
import ph.luxestay.api.dto.BookingStartResponse;
import ph.luxestay.api.dto.BookingStatusView;
import ph.luxestay.api.dto.BookingQuoteView;
import ph.luxestay.api.service.BookingFlowService;
import ph.luxestay.api.service.BookingQuoteService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.LocalDate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/v1")
public class BookingController {
    private final BookingFlowService flow;
    private final BookingQuoteService quotes;
    public BookingController(BookingFlowService flow, BookingQuoteService quotes) { this.flow = flow; this.quotes = quotes; }

    @GetMapping("/bookings/quote")
    public BookingQuoteView quote(@RequestParam String roomSlug,
                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkIn,
                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOut,
                                  @RequestParam @Min(1) @Max(20) int guests) {
        return quotes.quote(roomSlug, checkIn, checkOut, guests);
    }

    @PostMapping("/bookings")
    public BookingStartResponse create(@Valid @RequestBody BookingCreateRequest request,
                                       @RequestHeader("Idempotency-Key") @Size(min = 8, max = 128) String idempotencyKey,
                                       @AuthenticationPrincipal Jwt jwt) {
        UUID customerId=jwt==null?null:UUID.fromString(jwt.getSubject());
        return flow.start(request, idempotencyKey, customerId);
    }

    @GetMapping("/bookings/{reference}/status")
    public BookingStatusView status(@PathVariable String reference, @RequestHeader("X-Booking-Token") String token) {
        return flow.status(reference, token);
    }
}

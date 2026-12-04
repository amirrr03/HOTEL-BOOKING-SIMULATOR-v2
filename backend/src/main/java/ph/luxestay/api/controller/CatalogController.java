package ph.luxestay.api.controller;

import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import ph.luxestay.api.dto.*;
import ph.luxestay.api.service.CatalogService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class CatalogController {
    private final CatalogService catalog;
    public CatalogController(CatalogService catalog) { this.catalog = catalog; }

    @GetMapping("/hotel") public HotelView hotel() { return catalog.hotel(); }

    @GetMapping("/rooms")
    public List<RoomView> rooms(
            @RequestParam(required = false) @Min(1) @Max(20) Integer guests,
            @RequestParam(required = false) @DecimalMin("0.00") BigDecimal maxPrice,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkIn,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOut) {
        validateRange(checkIn, checkOut);
        return catalog.listRooms(guests, maxPrice, checkIn, checkOut);
    }

    @GetMapping("/rooms/{slug}") public RoomView room(@PathVariable String slug) { return catalog.room(slug); }

    @GetMapping("/rooms/{slug}/availability")
    public AvailabilityView availability(@PathVariable String slug,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        validateRange(from, to);
        if (from.isBefore(today()) || from.datesUntil(to).count() > 90) {
            throw new IllegalArgumentException("Date range must start today or later and cover no more than 90 nights.");
        }
        return catalog.availability(slug, from, to);
    }

    private static void validateRange(LocalDate start, LocalDate end) {
        if ((start == null) != (end == null)) throw new IllegalArgumentException("Both check-in and check-out dates are required.");
        if (start != null && (!end.isAfter(start) || start.isBefore(today()) || start.datesUntil(end).count() > 90))
            throw new IllegalArgumentException("Date range must be valid, start today or later, and cover no more than 90 nights.");
    }

    private static LocalDate today() { return LocalDate.now(ZoneId.of("Asia/Manila")); }
}

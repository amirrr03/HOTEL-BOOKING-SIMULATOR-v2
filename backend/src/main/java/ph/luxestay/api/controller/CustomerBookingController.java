package ph.luxestay.api.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import ph.luxestay.api.service.CustomerBookingService;
import ph.luxestay.api.service.CancellationService;
import ph.luxestay.api.service.ReceiptService;
import ph.luxestay.api.service.RescheduleService;
import ph.luxestay.api.service.EarlyCheckoutService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/me/bookings")
public class CustomerBookingController {
    private final CustomerBookingService bookings;
    private final CancellationService cancellations;
    private final ReceiptService receipts;
    private final RescheduleService reschedules;
    private final EarlyCheckoutService earlyCheckouts;
    public CustomerBookingController(CustomerBookingService bookings,CancellationService cancellations,ReceiptService receipts,RescheduleService reschedules,EarlyCheckoutService earlyCheckouts){this.bookings=bookings;this.cancellations=cancellations;this.receipts=receipts;this.reschedules=reschedules;this.earlyCheckouts=earlyCheckouts;}
    @GetMapping public List<CustomerBookingService.CustomerBooking> list(@AuthenticationPrincipal Jwt jwt){return bookings.list(UUID.fromString(jwt.getSubject()));}
    @PostMapping("/claim") public ClaimResult claim(@AuthenticationPrincipal Jwt jwt){return new ClaimResult(bookings.claimBookings(UUID.fromString(jwt.getSubject())));}
    @GetMapping("/{reference}/cancellation-preview") public CancellationService.CancellationPreview preview(@PathVariable String reference,@AuthenticationPrincipal Jwt jwt){return cancellations.preview(reference,UUID.fromString(jwt.getSubject()));}
    @PostMapping("/{reference}/cancel") public CancellationService.CancellationResult cancel(@PathVariable String reference,@Valid @RequestBody(required=false) CancelRequest body,@AuthenticationPrincipal Jwt jwt){return cancellations.cancel(reference,UUID.fromString(jwt.getSubject()),body==null?null:body.reason());}
    @GetMapping("/{reference}/receipt.pdf") public ResponseEntity<byte[]> receipt(@PathVariable String reference,@AuthenticationPrincipal Jwt jwt){
        byte[] pdf=receipts.receipt(UUID.fromString(jwt.getSubject()),reference);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"LuxeStay-"+reference+".pdf\"").body(pdf);
    }
    @PostMapping("/{reference}/reschedule") public RescheduleService.RescheduleResult reschedule(@PathVariable String reference,@Valid @RequestBody RescheduleRequest body,@AuthenticationPrincipal Jwt jwt){return reschedules.reschedule(reference,UUID.fromString(jwt.getSubject()),body.checkIn(),body.checkOut());}
    @GetMapping("/{reference}/reschedule-preview") public RescheduleService.ReschedulePreview reschedulePreview(@PathVariable String reference,@RequestParam java.time.LocalDate checkIn,@RequestParam java.time.LocalDate checkOut,@AuthenticationPrincipal Jwt jwt){return reschedules.preview(reference,UUID.fromString(jwt.getSubject()),checkIn,checkOut);}
    @GetMapping("/{reference}/early-checkout-preview") public EarlyCheckoutService.Preview earlyCheckoutPreview(@PathVariable String reference,@RequestParam java.time.LocalDate checkOut,@AuthenticationPrincipal Jwt jwt){return earlyCheckouts.preview(reference,UUID.fromString(jwt.getSubject()),checkOut);}
    @PostMapping("/{reference}/early-checkout") public EarlyCheckoutService.Result earlyCheckout(@PathVariable String reference,@Valid @RequestBody EarlyCheckoutRequest body,@AuthenticationPrincipal Jwt jwt){return earlyCheckouts.shorten(reference,UUID.fromString(jwt.getSubject()),body.checkOut());}
    public record ClaimResult(int claimedCount){}
    public record CancelRequest(@Size(max=500) String reason){}
    public record RescheduleRequest(@jakarta.validation.constraints.NotNull java.time.LocalDate checkIn,@jakarta.validation.constraints.NotNull java.time.LocalDate checkOut){}
    public record EarlyCheckoutRequest(@jakarta.validation.constraints.NotNull java.time.LocalDate checkOut){}
}

package ph.luxestay.api.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ph.luxestay.api.dto.*;
import ph.luxestay.api.model.PaymentMethod;
import ph.luxestay.api.model.PaymentStatus;
import java.util.UUID;

@Service
public class BookingFlowService {
    private final BookingReservationService reservations;
    private final PayMongoGateway gateway;
    private final BookingNotificationService notifications;
    private final String frontendBaseUrl;

    public BookingFlowService(BookingReservationService reservations, PayMongoGateway gateway,
                              BookingNotificationService notifications, @Value("${app.frontend-base-url}") String frontendBaseUrl) {
        this.reservations = reservations; this.gateway = gateway; this.notifications=notifications; this.frontendBaseUrl = frontendBaseUrl;
    }

    public BookingStartResponse start(BookingCreateRequest request, String idempotencyKey, UUID customerId) {
        if (request.paymentMethod().isOnline() && !gateway.isConfigured())
            throw new PaymentGatewayException("PayMongo checkout is not configured. Add a test secret key to backend/.env first.");
        BookingReservationService.Reservation reservation = reservations.reserve(request, idempotencyKey, customerId);
        notifications.enqueueBookingReceived(reservation.booking());
        if (request.paymentMethod().isOnline()) {
            if (reservation.payment().getStatus() == PaymentStatus.FAILED)
                throw new ConflictException("CHECKOUT_FAILED", "This checkout attempt has expired. Start a new booking to try again.");
            if (reservation.payment().getCheckoutUrl() == null) {
                PayMongoGateway.CheckoutSession session = gateway.createCheckout(reservation.booking(), reservation.statusToken(), frontendBaseUrl);
                reservations.attachCheckout(reservation.booking().getId(), session);
                reservation = reservations.get(reservation.booking().getId());
            }
        }
        return toResponse(reservation);
    }

    public BookingStatusView status(String reference, String token) {
        if (token == null || token.length() < 40) throw new NotFoundException("BOOKING_NOT_FOUND", "Booking could not be found.");
        BookingReservationService.BookingStatusViewData data = reservations.status(reference, token);
        var booking = data.booking();
        var payment = data.payment();
        return new BookingStatusView(booking.getReference(), booking.getStatus().name(), payment.getStatus().name(),
                booking.getPaymentMethod().name(), booking.getRoomNameSnapshot(), booking.getCheckIn(), booking.getCheckOut(),
                booking.getGuestCount(), booking.getTotalAmount(), booking.getHoldExpiresAt());
    }

    private static BookingStartResponse toResponse(BookingReservationService.Reservation reservation) {
        var booking = reservation.booking();
        var payment = reservation.payment();
        long nights = java.time.temporal.ChronoUnit.DAYS.between(booking.getCheckIn(), booking.getCheckOut());
        return new BookingStartResponse(booking.getReference(), booking.getStatus().name(), payment.getStatus().name(),
                booking.getPaymentMethod().name(), booking.getRoomNameSnapshot(), booking.getCheckIn(), booking.getCheckOut(),
                booking.getGuestCount(), nights, booking.getPricePerNightSnapshot(), booking.getTotalAmount(),
                booking.getHoldExpiresAt(), payment.getCheckoutUrl(), reservation.statusToken());
    }
}

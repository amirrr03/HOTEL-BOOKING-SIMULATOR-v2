package ph.luxestay.api.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ph.luxestay.api.model.PaymentMethod;

@Component
public class BookingHoldScheduler {
    private static final Logger log = LoggerFactory.getLogger(BookingHoldScheduler.class);
    private final BookingReservationService reservations;
    private final PayMongoGateway gateway;
    private final PayMongoWebhookService webhookService;
    private final String frontendBaseUrl;
    private final int extensionMinutes;

    public BookingHoldScheduler(BookingReservationService reservations, PayMongoGateway gateway,
                                PayMongoWebhookService webhookService,
                                @Value("${app.frontend-base-url}") String frontendBaseUrl,
                                @Value("${app.booking.expiry-extension-minutes}") int extensionMinutes) {
        this.reservations = reservations; this.gateway = gateway; this.webhookService = webhookService;
        this.frontendBaseUrl = frontendBaseUrl; this.extensionMinutes = extensionMinutes;
    }

    @Scheduled(fixedDelayString = "${app.booking.expiry-poll-ms:30000}")
    public void expireOverdueHolds() {
        for (BookingReservationService.Reservation hold : reservations.findDue()) {
            try {
                if (hold.booking().getPaymentMethod() == PaymentMethod.CASH) {
                    reservations.expireIfPending(hold.booking().getId());
                    continue;
                }
                expireOnlineHold(hold);
            } catch (RuntimeException e) {
                // Keep the room held if PayMongo cannot confirm that the checkout is closed.
                log.warn("Could not reconcile expired checkout for booking {} ({})", hold.booking().getReference(), e.getClass().getSimpleName());
            }
        }
    }

    private void expireOnlineHold(BookingReservationService.Reservation hold) {
        if (!gateway.isConfigured()) return;
        String sessionId = hold.payment().getProviderCheckoutSessionId();
        if (sessionId == null) {
            // Reusing the same provider idempotency key recovers a session if its first response was lost.
            PayMongoGateway.CheckoutSession recovered = gateway.createCheckout(hold.booking(), hold.statusToken(), frontendBaseUrl);
            reservations.attachCheckout(hold.booking().getId(), recovered);
            sessionId = recovered.id();
        }
        if (gateway.expireCheckout(sessionId)) {
            reservations.expireIfPending(hold.booking().getId());
            return;
        }

        JsonNode session = gateway.getCheckout(sessionId);
        JsonNode attributes = session == null ? null : session.path("data").path("attributes");
        if (attributes == null || attributes.isMissingNode()) {
            reservations.extendPendingHold(hold.booking().getId(), extensionMinutes);
            return;
        }
        String status = attributes.path("status").asText("");
        if (status.equalsIgnoreCase("expired")) {
            reservations.expireIfPending(hold.booking().getId());
            return;
        }
        if (containsPaidPayment(attributes)) {
            webhookService.reconcilePaidSession(session);
            return;
        }
        // PayMongo will reject expiry while a payment attempt is still processing.
        reservations.extendPendingHold(hold.booking().getId(), extensionMinutes);
    }

    private static boolean containsPaidPayment(JsonNode attributes) {
        JsonNode payments = attributes.path("payments");
        if (!payments.isArray()) payments = attributes.path("payment_intent").path("payments");
        if (!payments.isArray()) return false;
        for (JsonNode payment : payments) {
            JsonNode paymentAttributes = payment.has("attributes") ? payment.path("attributes") : payment;
            if ("paid".equalsIgnoreCase(paymentAttributes.path("status").asText())) return true;
        }
        return false;
    }
}

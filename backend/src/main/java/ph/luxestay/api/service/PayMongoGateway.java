package ph.luxestay.api.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import ph.luxestay.api.config.PayMongoProperties;
import ph.luxestay.api.model.Booking;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

@Component
public class PayMongoGateway {
    private final RestClient http;
    private final PayMongoProperties properties;

    public PayMongoGateway(RestClient payMongoRestClient, PayMongoProperties properties) {
        this.http = payMongoRestClient;
        this.properties = properties;
    }

    public boolean isConfigured() { return !properties.getSecretKey().isBlank(); }
    public boolean hasWebhookSecret() { return !properties.getWebhookSecret().isBlank(); }
    public boolean hasKnownMode() {
        return properties.getSecretKey().startsWith("sk_test_") || properties.getSecretKey().startsWith("sk_live_");
    }
    public boolean isExpectedMode(boolean liveMode) {
        return hasKnownMode() && properties.getSecretKey().startsWith("sk_live_") == liveMode;
    }

    public CheckoutSession createCheckout(Booking booking, String statusToken, String frontendBaseUrl) {
        requireConfigured();
        long cents;
        try { cents = booking.getTotalAmount().movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact(); }
        catch (ArithmeticException e) { throw new IllegalStateException("Booking amount cannot be represented in centavos.", e); }
        String encodedToken = java.net.URLEncoder.encode(statusToken, StandardCharsets.UTF_8);
        String encodedReference = java.net.URLEncoder.encode(booking.getReference(), StandardCharsets.UTF_8);
        String returnUrl = frontendBaseUrl.replaceAll("/+$", "") + "/payment-result?reference=" + encodedReference + "#token=" + encodedToken;
        var request = new CheckoutRequest(new Data(new Attributes(
                List.of(new LineItem(booking.getRoomNameSnapshot() + " · " + booking.getCheckIn() + " to " + booking.getCheckOut(), cents, "PHP", 1)),
                List.of(booking.getPaymentMethod().payMongoType()), returnUrl, returnUrl.replace("#token=", "&cancelled=true#token="), booking.getReference(),
                true, Map.of("booking_id", booking.getId().toString())
        )));

        JsonNode body;
        try {
            body = http.post().uri("/v2/checkout_sessions")
                    .headers(headers -> authorize(headers, "checkout-" + booking.getId()))
                    .body(request).retrieve().body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new PaymentGatewayException("GCash checkout could not be created. Please retry.", e);
        } catch (Exception e) {
            throw new PaymentGatewayException("GCash checkout could not be reached. Your room is held temporarily; retry this booking shortly.", e);
        }
        String id = body == null ? null : body.path("data").path("id").asText(null);
        String url = body == null ? null : body.path("data").path("attributes").path("checkout_url").asText(null);
        if (id == null || url == null || !url.startsWith("https://checkout.paymongo.com/"))
            throw new PaymentGatewayException("GCash provider returned an invalid checkout session.");
        return new CheckoutSession(id, url);
    }

    public CheckoutSession createRescheduleCheckout(Booking booking,java.util.UUID adjustmentId,BigDecimal amount,String frontendBaseUrl){
        requireConfigured();
        long cents;
        try{cents=amount.movePointRight(2).setScale(0,RoundingMode.UNNECESSARY).longValueExact();}
        catch(ArithmeticException e){throw new IllegalStateException("Reschedule amount cannot be represented in centavos.",e);}
        if(cents<=0)throw new IllegalArgumentException("A reschedule checkout must have a positive amount.");
        String adjustmentReference="LXS-RS-"+adjustmentId.toString().toUpperCase(java.util.Locale.ROOT);
        String successUrl=frontendBaseUrl.replaceAll("/+$","")+"/payment-result?reference="+java.net.URLEncoder.encode(booking.getReference(),StandardCharsets.UTF_8)+"&reschedule="+adjustmentId;
        var request=new CheckoutRequest(new Data(new Attributes(
                List.of(new LineItem("Date change · booking "+booking.getReference(),cents,"PHP",1)),List.of("gcash"),successUrl,successUrl+"&cancelled=true",adjustmentReference,true,
                Map.of("booking_id",booking.getId().toString(),"reschedule_adjustment_id",adjustmentId.toString())
        )));
        JsonNode body;
        try{body=http.post().uri("/v2/checkout_sessions").headers(headers->authorize(headers,"reschedule-"+adjustmentId)).body(request).retrieve().body(JsonNode.class);}
        catch(RestClientResponseException e){throw new PaymentGatewayException("The date-change payment could not be created. Your current reservation is unchanged.",e);}
        catch(Exception e){throw new PaymentGatewayException("The date-change payment provider could not be reached. Your current reservation is unchanged.",e);}
        String id=body==null?null:body.path("data").path("id").asText(null);String url=body==null?null:body.path("data").path("attributes").path("checkout_url").asText(null);
        if(id==null||url==null||!url.startsWith("https://checkout.paymongo.com/"))throw new PaymentGatewayException("GCash provider returned an invalid date-change checkout.");
        return new CheckoutSession(id,url);
    }

    public boolean expireCheckout(String sessionId) {
        requireConfigured();
        try {
            http.post().uri("/v2/checkout_sessions/{id}/expire", sessionId)
                    .headers(this::authorize).retrieve().toBodilessEntity();
            return true;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 400) return false;
            throw new PaymentGatewayException("Unable to expire the GCash checkout session yet.", e);
        } catch (Exception e) {
            throw new PaymentGatewayException("Unable to reach GCash to expire this checkout session.", e);
        }
    }

    public String checkoutStatus(String sessionId) {
        JsonNode response=getCheckout(sessionId);
        return response.path("data").path("attributes").path("status").asText("");
    }

    public JsonNode getCheckout(String sessionId) {
        requireConfigured();
        try {
            return http.get().uri("/v2/checkout_sessions/{id}", sessionId)
                    .headers(this::authorize).retrieve().body(JsonNode.class);
        } catch (Exception e) {
            throw new PaymentGatewayException("Unable to retrieve the GCash checkout session yet.", e);
        }
    }

    public RefundResult createRefund(String paymentId,long amountCents,String notes,String idempotencyKey) {
        requireConfigured();
        var request=new RefundCreate(new RefundData(new RefundAttributes(amountCents,paymentId,"requested_by_customer",notes)));
        JsonNode body;
        try {
            body=http.post().uri("/v1/refunds").headers(headers->{authorize(headers);headers.set("Idempotency-Key",idempotencyKey);})
                    .body(request).retrieve().body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new PaymentGatewayException("PayMongo could not accept the refund request.",e);
        } catch (Exception e) { throw new PaymentGatewayException("PayMongo could not be reached for the refund request.",e); }
        JsonNode data=body==null?null:body.path("data");
        String id=data==null?null:data.path("id").asText(null);
        String status=data==null?null:data.path("attributes").path("status").asText(null);
        if (id==null || status==null) throw new PaymentGatewayException("PayMongo returned an invalid refund response.");
        return new RefundResult(id,status);
    }

    public boolean verifySignature(byte[] rawBody, String header) {
        if (!hasWebhookSecret() || rawBody == null || header == null || header.isBlank()) return false;
        String direct = header.trim();
        String timestamp = null;
        java.util.List<String> provided = new java.util.ArrayList<>();
        if (direct.contains("=")) {
            for (String part : direct.split(",")) {
                String[] pair = part.trim().split("=", 2);
                if (pair.length != 2) continue;
                if (pair[0].equalsIgnoreCase("t")) timestamp = pair[1];
                if (pair[0].equalsIgnoreCase("li") || pair[0].equalsIgnoreCase("te") || pair[0].equalsIgnoreCase("signature")) provided.add(pair[1]);
            }
        } else provided.add(direct);
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(properties.getWebhookSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            java.util.List<byte[]> expected = new java.util.ArrayList<>();
            expected.add(mac.doFinal(rawBody));
            if (timestamp != null) {
                mac.reset();
                mac.init(new javax.crypto.spec.SecretKeySpec(properties.getWebhookSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
                expected.add(mac.doFinal(rawBody));
            }
            for (String candidate : provided) {
                byte[] bytes;
                try { bytes = java.util.HexFormat.of().parseHex(candidate); } catch (IllegalArgumentException ignored) { continue; }
                for (byte[] digest : expected) if (java.security.MessageDigest.isEqual(digest, bytes)) return true;
            }
            return false;
        } catch (Exception e) { return false; }
    }

    private void requireConfigured() {
        if (!isConfigured()) throw new PaymentGatewayException("GCash checkout is not configured. Set PAYMONGO_SECRET_KEY using a test-mode key first.");
    }
    private void authorize(HttpHeaders headers) { authorize(headers, null); }
    private void authorize(HttpHeaders headers, String idempotencyKey) {
        String basic = Base64.getEncoder().encodeToString((properties.getSecretKey() + ":").getBytes(StandardCharsets.UTF_8));
        headers.set(HttpHeaders.AUTHORIZATION, "Basic " + basic);
        headers.set(HttpHeaders.CONTENT_TYPE, "application/json");
        if (idempotencyKey != null) headers.set("Idempotency-Key", idempotencyKey);
    }

    public record CheckoutSession(String id, String url) {}
    public record RefundResult(String id,String status) {}
    private record CheckoutRequest(Data data) {}
    private record Data(Attributes attributes) {}
    private record Attributes(List<LineItem> line_items, List<String> payment_method_types, String success_url,
                              String cancel_url, String reference_number, boolean send_email_receipt,
                              Map<String, String> metadata) {}
    private record LineItem(String name, long amount, String currency, int quantity) {}
    private record RefundCreate(RefundData data) {}
    private record RefundData(RefundAttributes attributes) {}
    private record RefundAttributes(long amount,String payment_id,String reason,String notes) {}
}

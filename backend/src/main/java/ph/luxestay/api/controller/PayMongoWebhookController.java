package ph.luxestay.api.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import ph.luxestay.api.service.PayMongoWebhookService;
import java.io.IOException;

@RestController
@RequestMapping("/api/v1/webhooks")
public class PayMongoWebhookController {
    private final PayMongoWebhookService webhooks;
    public PayMongoWebhookController(PayMongoWebhookService webhooks) { this.webhooks = webhooks; }

    @PostMapping(value = "/paymongo", consumes = "application/json")
    public WebhookAcknowledgement payMongo(HttpServletRequest request) throws IOException {
        byte[] raw = request.getInputStream().readAllBytes();
        String signature = request.getHeader("Paymongo-Signature");
        if (signature == null) signature = request.getHeader("X-Paymongo-Signature");
        webhooks.accept(raw, signature);
        return new WebhookAcknowledgement(true);
    }

    public record WebhookAcknowledgement(boolean received) {}
}

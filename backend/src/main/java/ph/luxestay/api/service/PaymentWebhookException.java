package ph.luxestay.api.service;
public class PaymentWebhookException extends RuntimeException {
    private final int status;
    public PaymentWebhookException(int status, String message) { super(message); this.status = status; }
    public int getStatus() { return status; }
}

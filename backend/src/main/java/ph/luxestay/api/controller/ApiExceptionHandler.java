package ph.luxestay.api.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.web.bind.annotation.*;
import ph.luxestay.api.service.NotFoundException;
import ph.luxestay.api.service.ConflictException;
import ph.luxestay.api.service.PaymentGatewayException;
import ph.luxestay.api.service.PaymentWebhookException;
import ph.luxestay.api.service.AuthRateLimitService;
import ph.luxestay.api.service.AuthService;

@RestControllerAdvice
public class ApiExceptionHandler {
    public record ErrorResponse(String code, String message) {}
    @ExceptionHandler(NotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse notFound(NotFoundException exception) { return new ErrorResponse(exception.getCode(), exception.getMessage()); }
    @ExceptionHandler(ConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse conflict(ConflictException exception) { return new ErrorResponse(exception.getCode(), exception.getMessage()); }
    @ExceptionHandler(PaymentGatewayException.class)
    @ResponseStatus(HttpStatus.BAD_GATEWAY)
    public ErrorResponse gateway(PaymentGatewayException exception) { return new ErrorResponse("PAYMENT_PROVIDER_UNAVAILABLE", exception.getMessage()); }
    @ExceptionHandler(PaymentWebhookException.class)
    public ResponseEntity<ErrorResponse> webhook(PaymentWebhookException exception) {
        return ResponseEntity.status(exception.getStatus()).body(new ErrorResponse("WEBHOOK_REJECTED", exception.getMessage()));
    }
    @ExceptionHandler(AuthRateLimitService.RateLimitException.class)
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    public ErrorResponse rateLimited() { return new ErrorResponse("RATE_LIMITED", "Too many attempts. Try again later."); }
    @ExceptionHandler(AuthService.AuthException.class)
    public ResponseEntity<ErrorResponse> auth(AuthService.AuthException exception) {
        return ResponseEntity.status(exception.getStatus()).body(new ErrorResponse("AUTH_REQUEST_REJECTED", exception.getMessage()));
    }
    @ExceptionHandler({IllegalArgumentException.class, org.springframework.web.bind.MethodArgumentNotValidException.class, ConstraintViolationException.class, HttpMessageNotReadableException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse badRequest(Exception exception) {
        String message = exception instanceof IllegalArgumentException ? exception.getMessage() : "Check the request fields and try again.";
        return new ErrorResponse("INVALID_REQUEST", message);
    }
}

package ph.luxestay.api.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ph.luxestay.api.service.CustomerNotificationService;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/me/notifications")
public class CustomerNotificationController {
    private final CustomerNotificationService notifications;

    public CustomerNotificationController(CustomerNotificationService notifications) { this.notifications = notifications; }

    @GetMapping
    public List<CustomerNotificationService.NotificationView> list(@AuthenticationPrincipal Jwt jwt) {
        return notifications.list(UUID.fromString(jwt.getSubject()));
    }

    @PatchMapping("/{id}/read")
    public Map<String, String> markRead(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        notifications.markRead(UUID.fromString(jwt.getSubject()), id);
        return Map.of("message", "Notification marked as read.");
    }
}

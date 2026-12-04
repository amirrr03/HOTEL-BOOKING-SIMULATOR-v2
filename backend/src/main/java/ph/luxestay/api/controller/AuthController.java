package ph.luxestay.api.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import ph.luxestay.api.service.AuthService;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService auth;
    private final boolean secureCookie;
    public AuthController(AuthService auth,@Value("${app.auth.cookie-secure:false}") boolean secureCookie) { this.auth=auth; this.secureCookie=secureCookie; }

    @PostMapping("/register") public AuthPayload register(@Valid @RequestBody RegisterRequest body,HttpServletRequest request,HttpServletResponse response) {
        return issue(auth.register(body.email(),body.password(),body.phone(),ip(request)),response);
    }
    @PostMapping("/login") public AuthPayload login(@Valid @RequestBody LoginRequest body,HttpServletRequest request,HttpServletResponse response) {
        return issue(auth.login(body.email(),body.password(),ip(request)),response);
    }
    @PostMapping("/google") public AuthPayload google(@Valid @RequestBody GoogleRequest body,HttpServletRequest request,HttpServletResponse response) {
        return issue(auth.googleLogin(body.idToken(),ip(request)),response);
    }
    @PostMapping("/refresh") public AuthPayload refresh(@RequestHeader("X-LuxeStay-Auth") String authRequest,@CookieValue(name="luxestay_refresh",required=false) String token,HttpServletResponse response) {
        return issue(auth.refresh(token),response);
    }
    @PostMapping("/logout") public java.util.Map<String,String> logout(@RequestHeader("X-LuxeStay-Auth") String authRequest,@CookieValue(name="luxestay_refresh",required=false) String token,HttpServletResponse response) {
        auth.logout(token); clearCookie(response); return java.util.Map.of("message","Signed out.");
    }
    @GetMapping("/me") public UserPayload me(@AuthenticationPrincipal Jwt jwt) {
        return new UserPayload(UUID.fromString(jwt.getSubject()),jwt.getClaimAsString("email"),jwt.getClaimAsString("role"),Boolean.TRUE.equals(jwt.getClaim("email_verified")));
    }
    @PostMapping("/verify-email") public java.util.Map<String,String> verifyEmail(@Valid @RequestBody VerifyEmailRequest body) {
        auth.verifyEmail(body.token()); return java.util.Map.of("message","Email verified. Your account can now claim bookings.");
    }
    @PostMapping("/resend-verification") public java.util.Map<String,String> resendVerification(@Valid @RequestBody EmailRequest body,HttpServletRequest request) {
        auth.resendEmailVerification(body.email(),ip(request)); return java.util.Map.of("message","If verification is still needed, a new link will be sent.");
    }
    @PostMapping("/forgot-password") public java.util.Map<String,String> forgotPassword(@Valid @RequestBody EmailRequest body,HttpServletRequest request) {
        auth.forgotPassword(body.email(),ip(request)); return java.util.Map.of("message","If an account matches, password reset instructions will be sent.");
    }
    @PostMapping("/reset-password") public java.util.Map<String,String> resetPassword(@Valid @RequestBody ResetRequest body,HttpServletRequest request) {
        auth.resetPassword(body.token(),body.newPassword(),ip(request)); return java.util.Map.of("message","Password updated. Please sign in again.");
    }
    @PostMapping("/forgot-email") public AuthService.RecoveryStarted forgotEmail(@Valid @RequestBody PhoneRequest body,HttpServletRequest request) {
        return auth.startEmailRecovery(body.phone(),ip(request));
    }
    @PostMapping("/forgot-email/verify") public AuthService.RecoveryResult verifyForgotEmail(@Valid @RequestBody VerifyRecoveryRequest body,HttpServletRequest request) {
        var result=auth.verifyEmailRecovery(body.challengeId(),body.code(),ip(request));
        if (result.maskedEmails().isEmpty()) throw new AuthService.AuthException(400,"Verification failed or expired.");
        return result;
    }

    private AuthPayload issue(AuthService.Session session,HttpServletResponse response) {
        ResponseCookie cookie=ResponseCookie.from("luxestay_refresh",session.refreshToken()).httpOnly(true).secure(secureCookie)
                .sameSite("Strict").path("/api/v1/auth").maxAge(Duration.ofDays(30)).build();
        response.addHeader(HttpHeaders.SET_COOKIE,cookie.toString());
        return new AuthPayload(session.accessToken(),session.expiresAt(),session.user());
    }
    private void clearCookie(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE,ResponseCookie.from("luxestay_refresh","").httpOnly(true).secure(secureCookie).sameSite("Strict").path("/api/v1/auth").maxAge(Duration.ZERO).build().toString());
    }
    private static String ip(HttpServletRequest request) { return request.getRemoteAddr()==null?"unknown":request.getRemoteAddr(); }

    public record AuthPayload(String accessToken,Instant expiresAt,AuthService.UserView user) {}
    public record UserPayload(UUID id,String email,String role,boolean emailVerified) {}
    public record RegisterRequest(@NotBlank @Email @Size(max=254) String email,@NotBlank @Size(min=12,max=72) String password,@NotBlank @Size(max=30) String phone) {}
    public record LoginRequest(@NotBlank @Email @Size(max=254) String email,@NotBlank String password) {}
    public record GoogleRequest(@NotBlank @Size(max=8192) String idToken) {}
    public record EmailRequest(@NotBlank @Email @Size(max=254) String email) {}
    public record ResetRequest(@NotBlank @Size(max=128) String token,@NotBlank @Size(min=12,max=72) String newPassword) {}
    public record PhoneRequest(@NotBlank @Size(max=30) String phone) {}
    public record VerifyRecoveryRequest(@NotBlank String challengeId,@NotBlank @Pattern(regexp="\\d{6}") String code) {}
    public record VerifyEmailRequest(@NotBlank @Size(max=128) String token) {}
}

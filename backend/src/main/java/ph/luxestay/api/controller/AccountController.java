package ph.luxestay.api.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletResponse;
import ph.luxestay.api.service.AccountErasureService;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/me/account")
public class AccountController {
    private final AccountErasureService erasure;
    private final boolean secureCookie;

    public AccountController(AccountErasureService erasure, @Value("${app.auth.cookie-secure:false}") boolean secureCookie) {
        this.erasure = erasure;
        this.secureCookie = secureCookie;
    }

    @DeleteMapping
    public AccountErasureService.ErasureResult delete(@Valid @RequestBody DeleteAccountRequest body,
                                                     @AuthenticationPrincipal Jwt jwt, HttpServletResponse response) {
        var result = erasure.erase(UUID.fromString(jwt.getSubject()), body.confirmationEmail());
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("luxestay_refresh", "").httpOnly(true)
                .secure(secureCookie).sameSite("Strict").path("/api/v1/auth").maxAge(java.time.Duration.ZERO).build().toString());
        return result;
    }

    public record DeleteAccountRequest(@NotBlank @Email @Size(max = 254) String confirmationEmail) {}
}

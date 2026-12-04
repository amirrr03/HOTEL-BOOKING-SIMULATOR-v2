package ph.luxestay.api.service;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.net.http.HttpClient;
import static ph.luxestay.api.util.SqlTimestamps.utc;

@Service
public class AuthService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final JwtEncoder jwtEncoder;
    private final AuthRateLimitService limits;
    private final JavaMailSender mail;
    private final SemaphoreSmsSender sms;
    private final RestClient http = buildHttpClient();
    private final String googleClientId, frontendBaseUrl, fromAddress, otpPepper;

    public AuthService(JdbcTemplate jdbc, PasswordEncoder passwords, JwtEncoder jwtEncoder, AuthRateLimitService limits,
            JavaMailSender mail, SemaphoreSmsSender sms,
            @Value("${app.auth.google-client-id:}") String googleClientId,
            @Value("${app.frontend-base-url}") String frontendBaseUrl,
            @Value("${app.mail.from:no-reply@luxestay.local}") String fromAddress,
            @Value("${app.auth.otp-pepper:}") String otpPepper) {
        this.jdbc=jdbc; this.passwords=passwords; this.jwtEncoder=jwtEncoder; this.limits=limits; this.mail=mail; this.sms=sms;
        this.googleClientId=googleClientId; this.frontendBaseUrl=frontendBaseUrl; this.fromAddress=fromAddress; this.otpPepper=otpPepper;
    }

    @Transactional
    public Session register(String email, String password, String phone, String ip) {
        rate("register", ip, 8, Duration.ofHours(1));
        String normalizedEmail=normalizeEmail(email), normalizedPhone=normalizePhone(phone);
        ensurePassword(password);
        if (!jdbc.query("select id from app_user where lower(email)=lower(?)", (rs,n)->rs.getObject(1), normalizedEmail).isEmpty())
            throw new AuthException(409,"An account already uses this email.");
        UUID id=UUID.randomUUID();
        jdbc.update("insert into app_user(id,email,phone,password_hash,role) values(?,?,?,?, 'CUSTOMER')", id,normalizedEmail,normalizedPhone,passwords.encode(password));
        sendEmailVerification(id,normalizedEmail);
        return newSession(id,normalizedEmail,"CUSTOMER",false);
    }

    @Transactional
    public Session login(String email, String password, String ip) {
        String normalized=normalizeEmail(email);
        rate("login-ip", ip, 12, Duration.ofMinutes(15)); rate("login-email", normalized, 8, Duration.ofMinutes(15));
        User user=findByEmail(normalized);
        if (user==null || !user.enabled || user.passwordHash==null || password==null || password.getBytes(StandardCharsets.UTF_8).length>72 || !passwords.matches(password,user.passwordHash))
            throw new AuthException(401,"Email or password is incorrect.");
        return newSession(user.id,user.email,user.role,user.emailVerified);
    }

    public Session googleLogin(String idToken, String ip) {
        rate("google-login",ip,12,Duration.ofMinutes(15));
        if (googleClientId.isBlank()) throw new AuthException(503,"Google sign-in is not configured.");
        Map<String,Object> claims;
        try {
            String encoded=URLEncoder.encode(idToken, StandardCharsets.UTF_8);
            claims=http.get().uri("https://oauth2.googleapis.com/tokeninfo?id_token="+encoded).retrieve().body(Map.class);
        } catch (Exception e) { throw new AuthException(401,"Google sign-in could not be verified."); }
        if (claims==null || !googleClientId.equals(claims.get("aud")) || !"true".equals(String.valueOf(claims.get("email_verified")))
                || !Set.of("accounts.google.com","https://accounts.google.com").contains(String.valueOf(claims.get("iss"))))
            throw new AuthException(401,"Google sign-in could not be verified.");
        try { if (Long.parseLong(String.valueOf(claims.get("exp"))) <= Instant.now().getEpochSecond()) throw new AuthException(401,"Google sign-in expired."); }
        catch (NumberFormatException e) { throw new AuthException(401,"Google sign-in could not be verified."); }
        String email=normalizeEmail(String.valueOf(claims.get("email"))), subject=String.valueOf(claims.get("sub"));
        User user=jdbc.query("select id,email,phone,password_hash,google_subject,role,enabled,email_verified_at from app_user where google_subject=? or lower(email)=lower(?) order by case when google_subject=? then 0 else 1 end limit 1", (rs,n)->mapUser(rs), subject,email,subject).stream().findFirst().orElse(null);
        if (user==null) {
            UUID id=UUID.randomUUID(); jdbc.update("insert into app_user(id,email,google_subject,role,email_verified_at) values(?,?,?,'CUSTOMER',now())",id,email,subject); user=new User(id,email,null,null,subject,"CUSTOMER",true,true);
        } else {
            if (!user.enabled) throw new AuthException(403,"This account is disabled.");
            jdbc.update("update app_user set google_subject=coalesce(google_subject,?),email_verified_at=coalesce(email_verified_at,now()),updated_at=now() where id=?",subject,user.id);
            user=new User(user.id,user.email,user.phone,user.passwordHash,subject,user.role,true,true);
        }
        return newSession(user.id,user.email,user.role,user.emailVerified);
    }

    @Transactional
    public Session refresh(String rawToken) {
        if (rawToken==null || rawToken.isBlank()) throw new AuthException(401,"Session expired. Sign in again.");
        String hash=AuthRateLimitService.sha256(rawToken);
        List<User> rows=jdbc.query("select u.id,u.email,u.phone,u.password_hash,u.google_subject,u.role,u.enabled,u.email_verified_at from refresh_token r join app_user u on u.id=r.user_id where r.token_hash=? and r.revoked_at is null and r.expires_at>now()",(rs,n)->mapUser(rs),hash);
        if (rows.isEmpty() || !rows.get(0).enabled) throw new AuthException(401,"Session expired. Sign in again.");
        if (jdbc.update("update refresh_token set revoked_at=now() where token_hash=? and revoked_at is null and expires_at>now()",hash)!=1)
            throw new AuthException(401,"Session expired. Sign in again.");
        User u=rows.get(0); return newSession(u.id,u.email,u.role,u.emailVerified);
    }

    @Transactional
    public void logout(String rawToken) {
        if (rawToken!=null && !rawToken.isBlank()) jdbc.update("update refresh_token set revoked_at=now() where token_hash=? and revoked_at is null",AuthRateLimitService.sha256(rawToken));
    }

    public void forgotPassword(String email, String ip) {
        String normalized=normalizeEmail(email); rate("forgot-password-ip",ip,5,Duration.ofHours(1)); rate("forgot-password-email",normalized,3,Duration.ofHours(1));
        User user=findByEmail(normalized);
        if (user==null || !user.enabled) return;
        String token=randomToken();
        jdbc.update("insert into password_reset_token(id,user_id,token_hash,expires_at) values(?,?,?,?)",UUID.randomUUID(),user.id,AuthRateLimitService.sha256(token),utc(Instant.now().plus(Duration.ofMinutes(30))));
        try {
            var message=new SimpleMailMessage(); message.setFrom(fromAddress); message.setTo(user.email); message.setSubject("Reset your LuxeStay password");
            message.setText("Use this one-time link within 30 minutes: " + frontendBaseUrl + "/reset-password?token=" + token + "\nIf you did not request this, ignore this email."); mail.send(message);
        } catch (Exception ignored) { /* Generic response prevents email enumeration; never log reset tokens or addresses. */ }
    }

    @Transactional
    public void resetPassword(String token, String newPassword, String ip) {
        rate("reset-password",ip,8,Duration.ofHours(1)); ensurePassword(newPassword);
        String hash=AuthRateLimitService.sha256(token==null?"":token);
        List<UUID> ids=jdbc.query("select user_id from password_reset_token where token_hash=? and used_at is null and expires_at>now() for update",(rs,n)->rs.getObject(1,UUID.class),hash);
        if (ids.isEmpty()) throw new AuthException(400,"This password reset link is invalid or expired.");
        jdbc.update("update app_user set password_hash=?,updated_at=now() where id=?",passwords.encode(newPassword),ids.get(0));
        jdbc.update("update password_reset_token set used_at=now() where user_id=? and used_at is null",ids.get(0));
        jdbc.update("update refresh_token set revoked_at=now() where user_id=? and revoked_at is null",ids.get(0));
    }

    @Transactional
    public void verifyEmail(String token) {
        String hash=AuthRateLimitService.sha256(token==null?"":token);
        List<UUID> ids=jdbc.query("select user_id from email_verification_token where token_hash=? and used_at is null and expires_at>now() for update",(rs,n)->rs.getObject(1,UUID.class),hash);
        if (ids.isEmpty()) throw new AuthException(400,"This verification link is invalid or expired.");
        jdbc.update("update app_user set email_verified_at=coalesce(email_verified_at,now()),updated_at=now() where id=?",ids.get(0));
        jdbc.update("update email_verification_token set used_at=now() where user_id=? and used_at is null",ids.get(0));
    }

    public void resendEmailVerification(String email,String ip) {
        String normalized=normalizeEmail(email); rate("resend-email-verification-ip",ip,5,Duration.ofHours(1)); rate("resend-email-verification-email",normalized,3,Duration.ofHours(1));
        User user=findByEmail(normalized); if (user!=null && user.enabled && !user.emailVerified) sendEmailVerification(user.id,user.email);
    }

    private void sendEmailVerification(UUID userId,String email) {
        String token=randomToken();
        jdbc.update("insert into email_verification_token(id,user_id,token_hash,expires_at) values(?,?,?,?)",UUID.randomUUID(),userId,AuthRateLimitService.sha256(token),utc(Instant.now().plus(Duration.ofHours(24))));
        try {
            var message=new SimpleMailMessage(); message.setFrom(fromAddress); message.setTo(email); message.setSubject("Verify your LuxeStay email");
            message.setText("Verify your email within 24 hours: " + frontendBaseUrl + "/verify-email?token=" + token + "\nIf you did not create this account, ignore this email."); mail.send(message);
        } catch (Exception ignored) { /* Do not expose account existence or write email/token data to logs. */ }
    }

    public RecoveryStarted startEmailRecovery(String phone, String ip) {
        String normalized=normalizePhone(phone); rate("forgot-email-ip",ip,5,Duration.ofHours(1)); rate("forgot-email-phone",normalized,3,Duration.ofHours(1));
        UUID challenge=UUID.randomUUID();
        List<UUID> users=jdbc.query("select id from app_user where phone=? and enabled=true limit 1",(rs,n)->rs.getObject(1,UUID.class),normalized);
        if (!users.isEmpty() && !otpPepper.isBlank()) {
            String code=String.format("%06d",RANDOM.nextInt(1_000_000));
            jdbc.update("insert into email_recovery_otp(id,phone,code_hash,expires_at) values(?,?,?,?)",challenge,normalized,hmac(code),utc(Instant.now().plus(Duration.ofMinutes(5))));
            try { sms.send(normalized,"LuxeStay verification code: " + code + ". Expires in 5 minutes."); }
            catch (Exception ignored) { /* Keep the public response generic and do not log the code or phone. */ }
        }
        return new RecoveryStarted(challenge.toString(),"If an account uses that phone, a verification code will be sent.");
    }

    @Transactional
    public RecoveryResult verifyEmailRecovery(String challengeId, String code, String ip) {
        rate("verify-email-recovery",ip,10,Duration.ofMinutes(15));
        UUID id; try { id=UUID.fromString(challengeId); } catch (Exception e) { throw new AuthException(400,"Verification failed or expired."); }
        List<String> phones=jdbc.query("select phone from email_recovery_otp where id=? and verified_at is null and expires_at>now() and attempts<5 for update",(rs,n)->rs.getString(1),id);
        if (phones.isEmpty()) throw new AuthException(400,"Verification failed or expired.");
        String phone=phones.get(0);
        jdbc.update("update email_recovery_otp set attempts=attempts+1 where id=?",id);
        String actual=hmac(code==null?"":code);
        List<String> hashes=jdbc.query("select code_hash from email_recovery_otp where id=?",(rs,n)->rs.getString(1),id);
        if (hashes.isEmpty() || !MessageDigest.isEqual(actual.getBytes(StandardCharsets.UTF_8),hashes.get(0).getBytes(StandardCharsets.UTF_8)))
            return new RecoveryResult(List.of());
        jdbc.update("update email_recovery_otp set verified_at=now() where id=?",id);
        var masked=jdbc.query("select email from app_user where phone=? and enabled=true",(rs,n)->maskEmail(rs.getString(1)),phone);
        return new RecoveryResult(masked);
    }

    private Session newSession(UUID id,String email,String role,boolean emailVerified) {
        Instant now=Instant.now(), accessExpiry=now.plus(Duration.ofMinutes(15));
        JwtClaimsSet claims=JwtClaimsSet.builder().issuer("luxestay").subject(id.toString()).issuedAt(now).expiresAt(accessExpiry)
                .claim("email",email).claim("role",role).claim("email_verified",emailVerified).build();
        String access=jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims)).getTokenValue();
        String refresh=randomToken(); jdbc.update("insert into refresh_token(id,user_id,token_hash,expires_at) values(?,?,?,?)",UUID.randomUUID(),id,AuthRateLimitService.sha256(refresh),utc(now.plus(Duration.ofDays(30))));
        return new Session(access,refresh,accessExpiry,new UserView(id,email,role,emailVerified));
    }
    private void rate(String action,String key,int max,Duration window) { limits.enforce(action,key==null?"unknown":key,max,window); }
    private User findByEmail(String email) { return jdbc.query("select id,email,phone,password_hash,google_subject,role,enabled,email_verified_at from app_user where lower(email)=lower(?)",(rs,n)->mapUser(rs),email).stream().findFirst().orElse(null); }
    private static User mapUser(java.sql.ResultSet rs) throws java.sql.SQLException { return new User(rs.getObject("id",UUID.class),rs.getString("email"),rs.getString("phone"),rs.getString("password_hash"),rs.getString("google_subject"),rs.getString("role"),rs.getBoolean("enabled"),rs.getTimestamp("email_verified_at")!=null); }
    private static String normalizeEmail(String email) { if (email==null || email.isBlank()) throw new AuthException(400,"A valid email is required."); return email.trim().toLowerCase(Locale.ROOT); }
    public static String normalizePhone(String phone) {
        if (phone==null) throw new AuthException(400,"A valid Philippine mobile number is required.");
        String p=phone.replaceAll("[\\s()-]",""); if (p.startsWith("09") && p.length()==11) p="+63"+p.substring(1); if (p.startsWith("63")) p="+"+p;
        if (!p.matches("\\+639\\d{9}")) throw new AuthException(400,"Enter a valid Philippine mobile number."); return p;
    }
    private static void ensurePassword(String password) {
        if (password==null || password.length()<12 || password.getBytes(StandardCharsets.UTF_8).length>72)
            throw new AuthException(400,"Password must be at least 12 characters and no more than 72 UTF-8 bytes.");
    }
    private static String randomToken() { byte[] b=new byte[32]; RANDOM.nextBytes(b); return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
    private String hmac(String code) {
        if (otpPepper.isBlank()) throw new AuthException(503,"Phone recovery is not configured.");
        try { Mac mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(otpPepper.getBytes(StandardCharsets.UTF_8),"HmacSHA256")); return HexFormat.of().formatHex(mac.doFinal(code.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException("Could not protect recovery code.",e); }
    }
    private static String maskEmail(String email) { int at=email.indexOf('@'); if (at<1) return "***"; return email.substring(0,1)+"***"+email.substring(at); }
    private static RestClient buildHttpClient(){
        var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        var factory=new JdkClientHttpRequestFactory(client);factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().requestFactory(factory).build();
    }

    private record User(UUID id,String email,String phone,String passwordHash,String googleSubject,String role,boolean enabled,boolean emailVerified) {}
    public record UserView(UUID id,String email,String role,boolean emailVerified) {}
    public record Session(String accessToken,String refreshToken,Instant expiresAt,UserView user) {}
    public record RecoveryStarted(String challengeId,String message) {}
    public record RecoveryResult(List<String> maskedEmails) {}
    public static class AuthException extends RuntimeException { private final int status; public AuthException(int status,String message){super(message);this.status=status;} public int getStatus(){return status;} }
}

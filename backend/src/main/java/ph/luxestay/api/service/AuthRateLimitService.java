package ph.luxestay.api.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import static ph.luxestay.api.util.SqlTimestamps.utc;

@Service
public class AuthRateLimitService {
    private final JdbcTemplate jdbc;
    public AuthRateLimitService(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void enforce(String action, String key, int maximum, Duration window) {
        Instant start = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        long seconds = Math.max(1, window.toSeconds());
        start = Instant.ofEpochSecond((start.getEpochSecond() / seconds) * seconds);
        Integer attempts = jdbc.queryForObject("insert into auth_rate_limit(action,key_hash,window_start,attempts) values(?,?,?,1) on conflict(action,key_hash,window_start) do update set attempts=auth_rate_limit.attempts+1 returning attempts",
                Integer.class, action, sha256(key), utc(start));
        if (attempts != null && attempts > maximum) throw new RateLimitException();
    }

    public static String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException("SHA-256 is unavailable", e); }
    }

    public static class RateLimitException extends RuntimeException {}
}

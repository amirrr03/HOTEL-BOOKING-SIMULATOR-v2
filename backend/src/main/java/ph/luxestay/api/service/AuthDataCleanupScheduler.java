package ph.luxestay.api.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AuthDataCleanupScheduler {
    private final JdbcTemplate jdbc;
    public AuthDataCleanupScheduler(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    @Scheduled(cron = "0 17 * * * *")
    public void purgeExpiredAuthenticationData() {
        jdbc.update("delete from auth_rate_limit where window_start < now()-interval '2 days'");
        jdbc.update("delete from password_reset_token where expires_at < now()-interval '7 days' or used_at < now()-interval '7 days'");
        jdbc.update("delete from email_recovery_otp where expires_at < now()-interval '1 day' or verified_at < now()-interval '1 day'");
        jdbc.update("delete from refresh_token where (expires_at < now()-interval '30 days') or revoked_at < now()-interval '30 days'");
    }
}

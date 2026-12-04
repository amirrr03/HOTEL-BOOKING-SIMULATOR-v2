package ph.luxestay.api.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.luxestay.api.model.Booking;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.UUID;
import static ph.luxestay.api.util.SqlTimestamps.utc;

@Service
public class AccessCredentialService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ZoneId HOTEL_ZONE = ZoneId.of("Asia/Manila");
    private final JdbcTemplate jdbc;
    private final PhysicalLockActionService physicalLockActions;
    private final String key;
    private final int releaseHours;
    private final boolean enabled;

    public AccessCredentialService(JdbcTemplate jdbc, PhysicalLockActionService physicalLockActions,
            @Value("${app.access.encryption-key:}") String key,
            @Value("${app.access.release-hours:24}") int releaseHours,
            @Value("${app.access.enabled:false}") boolean enabled) {
        this.jdbc = jdbc; this.physicalLockActions = physicalLockActions; this.key = key; this.releaseHours = releaseHours; this.enabled = enabled;
        if (enabled && (releaseHours < 1 || releaseHours > 72 || !isValidKey(key)))
            throw new IllegalArgumentException("Access codes require a base64 AES-256 key and release window from 1 to 72 hours.");
    }

    /** Codes are generated only when an encryption key is installed; no plaintext is persisted. */
    @Transactional
    public void createForConfirmedBooking(Booking booking) {
        if (!enabled || key.isBlank()) return; // fail closed until door-code provisioning is configured
        try {
            String code = String.format("%08d", RANDOM.nextInt(100_000_000));
            byte[] nonce = new byte[12]; RANDOM.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(Base64.getDecoder().decode(key), "AES"), new GCMParameterSpec(128, nonce));
            byte[] encrypted = cipher.doFinal(code.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            byte[] combined = new byte[nonce.length + encrypted.length];
            System.arraycopy(nonce, 0, combined, 0, nonce.length); System.arraycopy(encrypted, 0, combined, nonce.length, encrypted.length);
            AccessWindow window = accessWindow(booking.getCheckIn(), booking.getCheckOut());
            jdbc.update("insert into access_credential(id,booking_id,encrypted_passcode,release_at,valid_from,expires_at) values(?,?,?,?,?,?) on conflict(booking_id) do nothing",
                    UUID.randomUUID(), booking.getId(), Base64.getEncoder().encodeToString(combined), utc(window.releaseAt), utc(window.validFrom), utc(window.expiresAt));
        } catch (Exception e) { throw new IllegalStateException("Could not securely provision the room credential.", e); }
    }

    @Transactional
    public void rotateForReschedule(Booking booking) {
        physicalLockActions.queueRemoval(booking.getId(), "RESCHEDULED");
        if(!enabled||key.isBlank()){jdbc.update("update access_credential set revoked_at=now() where booking_id=? and revoked_at is null",booking.getId());return;}
        try{
            String code=String.format("%08d",RANDOM.nextInt(100_000_000));byte[] nonce=new byte[12];RANDOM.nextBytes(nonce);
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(Base64.getDecoder().decode(key),"AES"),new GCMParameterSpec(128,nonce));
            byte[] encrypted=cipher.doFinal(code.getBytes(java.nio.charset.StandardCharsets.UTF_8));byte[] combined=new byte[nonce.length+encrypted.length];
            System.arraycopy(nonce,0,combined,0,nonce.length);System.arraycopy(encrypted,0,combined,nonce.length,encrypted.length);
            AccessWindow window=accessWindow(booking.getCheckIn(),booking.getCheckOut());
            jdbc.update("insert into access_credential(id,booking_id,encrypted_passcode,release_at,valid_from,expires_at) values(?,?,?,?,?,?) on conflict(booking_id) do update set encrypted_passcode=excluded.encrypted_passcode,release_at=excluded.release_at,valid_from=excluded.valid_from,expires_at=excluded.expires_at,released_at=null,provisioned_at=null,revoked_at=null,created_at=now()",
                    UUID.randomUUID(),booking.getId(),Base64.getEncoder().encodeToString(combined),utc(window.releaseAt),utc(window.validFrom),utc(window.expiresAt));
        }catch(Exception e){throw new IllegalStateException("Could not securely rotate the room credential.",e);}
    }

    @Transactional
    public void shortenStay(Booking booking) {
        var targetExpiresAt = accessWindow(booking.getCheckIn(), booking.getCheckOut()).expiresAt;
        physicalLockActions.queueExpiryUpdate(booking.getId(), targetExpiresAt);
        jdbc.update("update access_credential set expires_at=? where booking_id=? and revoked_at is null", utc(targetExpiresAt), booking.getId());
    }

    private AccessWindow accessWindow(LocalDate checkIn, LocalDate checkOut) {
        HotelTimes times = jdbc.queryForObject("select passcode_release_hours,hotel_check_in_time,hotel_check_out_time from operational_policy where id=1",
                (rs, row) -> new HotelTimes(rs.getInt("passcode_release_hours"), rs.getObject("hotel_check_in_time", LocalTime.class), rs.getObject("hotel_check_out_time", LocalTime.class)));
        var window = HotelStayAccessWindow.calculate(checkIn, checkOut, times.checkInTime, times.checkOutTime, times.releaseHours, HOTEL_ZONE);
        return new AccessWindow(window.releaseAt(), window.validFrom(), window.expiresAt());
    }

    public String decrypt(String encoded) {
        try {
            byte[] all = Base64.getDecoder().decode(encoded);
            byte[] nonce = java.util.Arrays.copyOfRange(all, 0, 12);
            byte[] ciphertext = java.util.Arrays.copyOfRange(all, 12, all.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Base64.getDecoder().decode(key), "AES"), new GCMParameterSpec(128, nonce));
            return new String(cipher.doFinal(ciphertext), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) { throw new IllegalStateException("Could not decrypt room credential.", e); }
    }

    public boolean canDecrypt() { return isValidKey(key); }

    private static boolean isValidKey(String encoded) {
        try { return Base64.getDecoder().decode(encoded).length == 32; }
        catch (IllegalArgumentException e) { return false; }
    }

    private record HotelTimes(int releaseHours, LocalTime checkInTime, LocalTime checkOutTime) {}
    private record AccessWindow(Instant releaseAt, Instant validFrom, Instant expiresAt) {}
}

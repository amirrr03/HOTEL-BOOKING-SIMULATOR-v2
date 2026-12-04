package ph.luxestay.api.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class AccountErasureService {
    private final JdbcTemplate jdbc;

    public AccountErasureService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public ErasureResult erase(UUID userId, String confirmationEmail) {
        List<Account> accounts = jdbc.query("""
                select email, phone, role from app_user where id=? and enabled=true for update
                """, (rs, row) -> new Account(rs.getString("email"), rs.getString("phone"), rs.getString("role")), userId);
        if (accounts.isEmpty()) throw new NotFoundException("ACCOUNT_NOT_FOUND", "This account is no longer available.");
        Account account = accounts.get(0);
        if (!"CUSTOMER".equals(account.role()))
            throw new ConflictException("STAFF_ACCOUNT_CANNOT_BE_DELETED", "Staff accounts must be removed by a trusted administrator.");
        if (confirmationEmail == null || !account.email().equalsIgnoreCase(confirmationEmail.trim()))
            throw new IllegalArgumentException("Enter the email address on your account to confirm deletion.");

        String related = "(customer_user_id=? or lower(guest_email)=lower(?))";
        Integer activeBookings = jdbc.queryForObject("select count(*) from booking where " + related + " and status in ('PENDING','CONFIRMED','RESCHEDULED')", Integer.class, userId, account.email());
        Integer unresolvedPayments = jdbc.queryForObject("""
                select count(*) from booking b join booking_payment p on p.booking_id=b.id
                where (b.customer_user_id=? or lower(b.guest_email)=lower(?)) and p.status in ('PENDING','REFUND_PENDING')
                """, Integer.class, userId, account.email());
        Integer unresolvedRefunds = jdbc.queryForObject("""
                select count(*) from booking b join refund r on r.booking_id=b.id
                where (b.customer_user_id=? or lower(b.guest_email)=lower(?)) and r.status in ('PENDING','PROCESSING','FAILED')
                """, Integer.class, userId, account.email());
        Integer pendingDateChanges = jdbc.queryForObject("""
                select count(*) from booking b join reschedule_adjustment a on a.booking_id=b.id
                where (b.customer_user_id=? or lower(b.guest_email)=lower(?)) and a.status in ('PENDING','REFUND_PENDING')
                """, Integer.class, userId, account.email());
        Integer activeTickets = jdbc.queryForObject("""
                select count(*) from support_ticket where (customer_user_id=? or lower(email)=lower(?))
                and status in ('OPEN','IN_PROGRESS')
                """, Integer.class, userId, account.email());
        if (count(activeBookings) + count(unresolvedPayments) + count(unresolvedRefunds)
                + count(pendingDateChanges) + count(activeTickets) > 0)
            throw new ConflictException("ACCOUNT_HAS_OPEN_ITEMS", "Resolve active bookings, payment or refund processing, date changes, and open support requests before deleting this account.");

        int tickets = jdbc.update("delete from support_ticket where customer_user_id=? or lower(email)=lower(?)", userId, account.email());
        int notifications = jdbc.update("delete from notification where booking_id in (select id from booking where " + related + ")", userId, account.email());
        int credentials = jdbc.update("delete from access_credential where booking_id in (select id from booking where " + related + ")", userId, account.email());
        int bookings = jdbc.update("""
                update booking set customer_user_id=null, guest_name='Deleted customer',
                    guest_email='erased+'||replace(id::text,'-','')||'@privacy.invalid', guest_phone='[redacted]',
                    cancellation_reason=null, status_access_token_hash=?
                where customer_user_id=? or lower(guest_email)=lower(?)
                """, AuthRateLimitService.sha256(UUID.randomUUID().toString()), userId, account.email());
        jdbc.update("delete from email_recovery_otp where phone=?", account.phone());
        jdbc.update("delete from auth_rate_limit where key_hash in (?,?)",
                AuthRateLimitService.sha256(account.email().toLowerCase(java.util.Locale.ROOT)),
                account.phone() == null ? "" : AuthRateLimitService.sha256(account.phone()));
        jdbc.update("delete from app_user where id=?", userId);

        UUID recordId = UUID.randomUUID();
        jdbc.update("""
                insert into privacy_erasure_log(id,bookings_anonymized,support_tickets_deleted,notifications_deleted,credentials_deleted)
                values(?,?,?,?,?)
                """, recordId, bookings, tickets, notifications, credentials);
        return new ErasureResult("Account deleted. Booking and payment records needed for hotel operations were retained without your contact details.");
    }

    private static int count(Integer value) { return value == null ? 0 : value; }
    record Account(String email, String phone, String role) {}
    public record ErasureResult(String message) {}
}

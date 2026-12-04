package ph.luxestay.api.service;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.io.Console;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** One-shot, interactive creation of the first trusted administrator. */
@Component
public final class AdminProvisioningRunner implements ApplicationRunner {
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final ConfigurableApplicationContext context;

    public AdminProvisioningRunner(
            JdbcTemplate jdbc,
            PasswordEncoder passwords,
            ConfigurableApplicationContext context) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!args.containsOption("provision-admin")) return;

        try {
            provision();
        } finally {
            // This command is a one-shot database operation, not a running API server.
            context.close();
        }
    }

    private void provision() {
        Console console = System.console();
        if (console == null) {
            throw new IllegalStateException("Run this command from an interactive terminal so the password can be entered securely.");
        }

        String email = console.readLine("New admin email: ");
        if (email == null) throw new IllegalStateException("No email was entered.");
        email = email.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            throw new IllegalArgumentException("Enter a valid email address (maximum 254 characters).");
        }

        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from app_user where lower(email)=lower(?))", Boolean.class, email))) {
            throw new IllegalArgumentException("An account already uses that email. No account was changed.");
        }

        char[] password = console.readPassword("New admin password (12–72 UTF-8 bytes): ");
        char[] confirmation = console.readPassword("Confirm admin password: ");
        if (password == null || confirmation == null) {
            clear(password, confirmation);
            throw new IllegalStateException("Password input was cancelled.");
        }

        try {
            int byteLength = new String(password).getBytes(StandardCharsets.UTF_8).length;
            if (byteLength < 12 || byteLength > 72) {
                throw new IllegalArgumentException("The password must be between 12 and 72 UTF-8 bytes.");
            }
            if (!Arrays.equals(password, confirmation)) {
                throw new IllegalArgumentException("The passwords did not match. No account was created.");
            }

            jdbc.update(
                    "insert into app_user(id,email,password_hash,role,email_verified_at) values(?,?,?,'ADMIN',now())",
                    UUID.randomUUID(), email, passwords.encode(new String(password)));
            console.printf("Administrator account created for %s.%n", email);
        } finally {
            clear(password, confirmation);
        }
    }

    private static void clear(char[]... values) {
        for (char[] value : values) {
            if (value != null) Arrays.fill(value, '\0');
        }
    }
}

package ph.luxestay.api.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BookingStatusTokenServiceTest {
    @Test
    void tokenIsStableForIdempotentReplayAndDifferentForOtherKeys() {
        BookingStatusTokenService tokens = new BookingStatusTokenService("unit-test-secret-value-that-is-long-enough");
        String first = tokens.issue("request-key-a");
        assertEquals(first, tokens.issue("request-key-a"));
        assertNotEquals(first, tokens.issue("request-key-b"));
        assertNotEquals(first, tokens.hash(first));
    }
}

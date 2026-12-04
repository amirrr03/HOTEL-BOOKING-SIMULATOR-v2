package ph.luxestay.api.util;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** Converts UTC instants to the JDBC type PostgreSQL expects for TIMESTAMPTZ. */
public final class SqlTimestamps {
    private SqlTimestamps() {}

    public static OffsetDateTime utc(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}

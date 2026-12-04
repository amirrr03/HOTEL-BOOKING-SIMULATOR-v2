CREATE TABLE notification (
    id UUID PRIMARY KEY,
    booking_id UUID NOT NULL REFERENCES booking(id),
    channel VARCHAR(12) NOT NULL CHECK (channel IN ('EMAIL', 'SMS')),
    template VARCHAR(32) NOT NULL CHECK (template IN ('BOOKING_CONFIRMED', 'ACCESS_CODE')),
    recipient VARCHAR(254) NOT NULL,
    delivery_status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (delivery_status IN ('PENDING', 'PROCESSING', 'SENT', 'CANCELLED')),
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_error_code VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    sent_at TIMESTAMPTZ,
    CONSTRAINT uq_notification_booking_channel_template UNIQUE (booking_id, channel, template)
);
CREATE INDEX ix_notification_due ON notification (next_attempt_at) WHERE delivery_status IN ('PENDING', 'PROCESSING');

CREATE TABLE access_credential (
    id UUID PRIMARY KEY,
    booking_id UUID NOT NULL UNIQUE REFERENCES booking(id),
    encrypted_passcode TEXT NOT NULL,
    release_at TIMESTAMPTZ NOT NULL,
    valid_from TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    released_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (valid_from < expires_at)
);

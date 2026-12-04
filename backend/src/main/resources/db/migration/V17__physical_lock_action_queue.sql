CREATE TABLE physical_lock_action (
    id UUID PRIMARY KEY,
    booking_id UUID NOT NULL REFERENCES booking(id),
    action_type VARCHAR(24) NOT NULL CHECK (action_type IN ('REMOVE_CODE', 'UPDATE_EXPIRY')),
    room_number_snapshot VARCHAR(30) NOT NULL,
    encrypted_passcode TEXT,
    reason VARCHAR(32) NOT NULL CHECK (reason IN ('CUSTOMER_CANCELLED', 'HOTEL_CANCELLED', 'RESCHEDULED', 'EARLY_CHECKOUT')),
    valid_from TIMESTAMPTZ NOT NULL,
    previous_expires_at TIMESTAMPTZ NOT NULL,
    target_expires_at TIMESTAMPTZ,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'COMPLETED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,
    CHECK (action_type <> 'UPDATE_EXPIRY' OR target_expires_at IS NOT NULL)
);
CREATE INDEX physical_lock_action_pending_idx ON physical_lock_action(created_at)
    WHERE status = 'PENDING';

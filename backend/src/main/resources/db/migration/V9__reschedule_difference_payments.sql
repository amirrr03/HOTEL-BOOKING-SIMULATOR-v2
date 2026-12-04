CREATE TABLE reschedule_adjustment (
    id UUID PRIMARY KEY,
    booking_id UUID NOT NULL REFERENCES booking(id),
    room_unit_id UUID NOT NULL REFERENCES room_unit(id),
    actor_user_id UUID REFERENCES app_user(id),
    previous_check_in DATE NOT NULL,
    previous_check_out DATE NOT NULL,
    proposed_check_in DATE NOT NULL,
    proposed_check_out DATE NOT NULL,
    old_total NUMERIC(12,2) NOT NULL,
    proposed_total NUMERIC(12,2) NOT NULL,
    amount_due NUMERIC(12,2) NOT NULL CHECK(amount_due > 0),
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','PAID','FAILED','EXPIRED','REFUND_PENDING','REFUNDED')),
    provider_checkout_session_id VARCHAR(120) UNIQUE,
    checkout_url TEXT,
    provider_payment_id VARCHAR(120) UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK(proposed_check_out > proposed_check_in),
    CHECK(previous_check_out > previous_check_in)
);
CREATE INDEX ix_reschedule_adjustment_pending ON reschedule_adjustment(room_unit_id,proposed_check_in,proposed_check_out) WHERE status='PENDING';

ALTER TABLE refund ADD COLUMN provider_payment_id VARCHAR(100);

ALTER TABLE operational_policy
    ADD COLUMN early_checkout_refund_percent NUMERIC(5,2) NOT NULL DEFAULT 0
    CHECK (early_checkout_refund_percent BETWEEN 0 AND 100);

CREATE TABLE early_checkout_history (
    id UUID PRIMARY KEY,
    booking_id UUID NOT NULL REFERENCES booking(id),
    actor_user_id UUID REFERENCES app_user(id),
    previous_check_out DATE NOT NULL,
    new_check_out DATE NOT NULL,
    unused_nights INTEGER NOT NULL CHECK (unused_nights > 0),
    previous_total NUMERIC(12,2) NOT NULL,
    revised_total NUMERIC(12,2) NOT NULL,
    refund_amount NUMERIC(12,2) NOT NULL CHECK (refund_amount >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (new_check_out < previous_check_out)
);

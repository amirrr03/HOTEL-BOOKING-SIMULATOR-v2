CREATE TABLE customer_notification (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    booking_id UUID NOT NULL REFERENCES booking(id) ON DELETE CASCADE,
    template VARCHAR(32) NOT NULL CHECK (template IN ('BOOKING_CONFIRMED','CANCELLATION_CONFIRMED','REFUND_PROCESSED','BOOKING_RESCHEDULED','ACCESS_CODE')),
    title VARCHAR(120) NOT NULL,
    message VARCHAR(500) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    read_at TIMESTAMPTZ
);
CREATE INDEX ix_customer_notification_user ON customer_notification(user_id,created_at DESC);

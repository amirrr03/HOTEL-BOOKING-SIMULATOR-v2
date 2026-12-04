ALTER TABLE app_user ADD COLUMN email_verified_at TIMESTAMPTZ;
CREATE TABLE email_verification_token (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE booking ADD COLUMN customer_user_id UUID REFERENCES app_user(id) ON DELETE SET NULL;
ALTER TABLE booking ADD COLUMN cancelled_by VARCHAR(16) CHECK (cancelled_by IN ('CUSTOMER','ADMIN','SYSTEM'));
ALTER TABLE booking ADD COLUMN cancellation_reason VARCHAR(500);
ALTER TABLE booking ADD COLUMN cancelled_at TIMESTAMPTZ;
CREATE INDEX ix_booking_customer_user ON booking(customer_user_id, created_at DESC);
CREATE INDEX ix_booking_guest_email ON booking(lower(guest_email), created_at DESC);

CREATE TABLE cancellation_policy (
    id UUID PRIMARY KEY,
    minimum_days_before INTEGER NOT NULL CHECK (minimum_days_before >= 0),
    refund_percent NUMERIC(5,2) NOT NULL CHECK (refund_percent BETWEEN 0 AND 100),
    retained_deposit NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (retained_deposit >= 0),
    effective_from DATE NOT NULL DEFAULT CURRENT_DATE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE(minimum_days_before, effective_from)
);
INSERT INTO cancellation_policy(id,minimum_days_before,refund_percent,retained_deposit) VALUES
 (gen_random_uuid(),7,100,0), (gen_random_uuid(),3,50,0), (gen_random_uuid(),0,100,0);

CREATE TABLE peak_season_rule (
    id UUID PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    minimum_days_before INTEGER NOT NULL CHECK (minimum_days_before >= 0),
    refund_percent NUMERIC(5,2) NOT NULL CHECK (refund_percent BETWEEN 0 AND 100),
    retained_deposit NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (retained_deposit >= 0),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (end_date > start_date)
);

CREATE TABLE reschedule_policy (
    id SMALLINT PRIMARY KEY CHECK(id=1),
    minimum_days_before INTEGER NOT NULL DEFAULT 3 CHECK (minimum_days_before >= 0),
    free_changes INTEGER NOT NULL DEFAULT 1 CHECK (free_changes >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO reschedule_policy(id) VALUES(1);

CREATE TABLE reschedule_history (
    id UUID PRIMARY KEY,
    booking_id UUID NOT NULL REFERENCES booking(id),
    previous_check_in DATE NOT NULL,
    previous_check_out DATE NOT NULL,
    new_check_in DATE NOT NULL,
    new_check_out DATE NOT NULL,
    old_total NUMERIC(12,2) NOT NULL,
    new_total NUMERIC(12,2) NOT NULL,
    price_delta NUMERIC(12,2) NOT NULL,
    actor_user_id UUID REFERENCES app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE refund (
    id UUID PRIMARY KEY,
    booking_id UUID NOT NULL REFERENCES booking(id),
    payment_id UUID NOT NULL REFERENCES booking_payment(id),
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    reason VARCHAR(500) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PROCESSING','SUCCEEDED','FAILED')),
    provider_refund_id VARCHAR(120) UNIQUE,
    idempotency_key VARCHAR(128) NOT NULL UNIQUE,
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_error_code VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ
);
CREATE INDEX ix_refund_due ON refund(status,created_at) WHERE status IN ('PENDING','FAILED');

ALTER TABLE notification DROP CONSTRAINT notification_template_check;
ALTER TABLE notification ADD CONSTRAINT notification_template_check CHECK (template IN ('BOOKING_CONFIRMED','ACCESS_CODE','CANCELLATION_CONFIRMED','REFUND_PROCESSED','BOOKING_RESCHEDULED'));

ALTER TABLE booking_payment DROP CONSTRAINT booking_payment_status_check;
ALTER TABLE booking_payment ADD CONSTRAINT booking_payment_status_check CHECK (status IN ('PENDING','PAID','FAILED','REFUND_PENDING','PARTIALLY_REFUNDED','REFUNDED'));

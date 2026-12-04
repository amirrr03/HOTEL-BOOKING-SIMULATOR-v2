CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE booking (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  reference VARCHAR(40) NOT NULL UNIQUE,
  room_unit_id UUID NOT NULL REFERENCES room_unit(id),
  room_name_snapshot VARCHAR(160) NOT NULL,
  check_in DATE NOT NULL,
  check_out DATE NOT NULL,
  guest_count INTEGER NOT NULL CHECK (guest_count > 0),
  guest_name VARCHAR(160) NOT NULL,
  guest_email VARCHAR(254) NOT NULL,
  guest_phone VARCHAR(30) NOT NULL,
  price_per_night_snapshot NUMERIC(12,2) NOT NULL CHECK (price_per_night_snapshot >= 0),
  total_amount NUMERIC(12,2) NOT NULL CHECK (total_amount >= 0),
  currency VARCHAR(3) NOT NULL DEFAULT 'PHP' CHECK (currency = 'PHP'),
  status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING','CONFIRMED','RESCHEDULED','CANCELLED','EXPIRED','COMPLETED')),
  payment_method VARCHAR(12) NOT NULL CHECK (payment_method IN ('GCASH','CASH')),
  hold_expires_at TIMESTAMPTZ NOT NULL,
  privacy_consent_at TIMESTAMPTZ NOT NULL,
  terms_accepted_at TIMESTAMPTZ NOT NULL,
  client_request_key VARCHAR(128) NOT NULL UNIQUE,
  request_fingerprint VARCHAR(64) NOT NULL,
  status_access_token_hash VARCHAR(64) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (check_out > check_in),
  EXCLUDE USING gist (room_unit_id WITH =, daterange(check_in, check_out, '[)') WITH &&)
    WHERE (status IN ('PENDING','CONFIRMED','RESCHEDULED'))
);
CREATE INDEX booking_expiry_idx ON booking(status, hold_expires_at) WHERE status = 'PENDING';
CREATE INDEX booking_guest_email_idx ON booking(guest_email, created_at DESC);

CREATE TABLE booking_payment (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  booking_id UUID NOT NULL UNIQUE REFERENCES booking(id),
  provider VARCHAR(20) NOT NULL CHECK (provider IN ('PAYMONGO','CASH')),
  status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING','PAID','FAILED','REFUND_PENDING','REFUNDED')),
  amount NUMERIC(12,2) NOT NULL CHECK (amount >= 0),
  currency VARCHAR(3) NOT NULL DEFAULT 'PHP' CHECK (currency = 'PHP'),
  provider_checkout_session_id VARCHAR(100) UNIQUE,
  provider_payment_id VARCHAR(100) UNIQUE,
  checkout_url TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE payment_webhook_event (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  provider_event_id VARCHAR(120) NOT NULL UNIQUE,
  event_type VARCHAR(120) NOT NULL,
  received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  processed_at TIMESTAMPTZ
);

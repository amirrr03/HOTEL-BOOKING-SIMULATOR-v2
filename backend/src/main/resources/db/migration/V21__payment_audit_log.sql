CREATE TABLE payment_audit_log (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id UUID NOT NULL REFERENCES booking(id),
    payment_id UUID NOT NULL REFERENCES booking_payment(id),
    event_type VARCHAR(48) NOT NULL,
    actor_type VARCHAR(16) NOT NULL CHECK (actor_type IN ('SYSTEM','PAYMONGO','STAFF','CUSTOMER')),
    provider_event_id VARCHAR(120),
    provider_object_id VARCHAR(120),
    amount NUMERIC(12,2) CHECK (amount IS NULL OR amount >= 0),
    currency VARCHAR(3) NOT NULL DEFAULT 'PHP' CHECK (char_length(currency) = 3),
    detail_code VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_payment_audit_booking_created
    ON payment_audit_log(booking_id, created_at DESC);
CREATE UNIQUE INDEX uq_payment_audit_provider_event
    ON payment_audit_log(payment_id, event_type, provider_event_id)
    WHERE provider_event_id IS NOT NULL;
CREATE UNIQUE INDEX uq_payment_audit_provider_object
    ON payment_audit_log(payment_id, event_type, provider_object_id)
    WHERE provider_object_id IS NOT NULL;

CREATE FUNCTION prevent_payment_audit_log_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'payment_audit_log rows are append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER payment_audit_log_immutable
    BEFORE UPDATE OR DELETE ON payment_audit_log
    FOR EACH ROW EXECUTE FUNCTION prevent_payment_audit_log_mutation();

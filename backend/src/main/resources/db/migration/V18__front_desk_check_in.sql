CREATE TABLE booking_check_in (
    booking_id UUID PRIMARY KEY REFERENCES booking(id),
    id_document_type VARCHAR(24) NOT NULL CHECK (id_document_type IN ('GOVERNMENT_ID', 'PASSPORT', 'DRIVER_LICENSE', 'OTHER')),
    identity_verified_at TIMESTAMPTZ NOT NULL,
    identity_verified_by UUID NOT NULL REFERENCES app_user(id),
    checked_in_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX booking_check_in_today_idx ON booking_check_in(checked_in_at DESC);

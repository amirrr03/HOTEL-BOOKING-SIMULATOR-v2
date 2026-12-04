ALTER TABLE admin_audit_log DROP CONSTRAINT admin_audit_log_actor_user_id_fkey;
ALTER TABLE admin_audit_log ADD CONSTRAINT admin_audit_log_actor_user_id_fkey
    FOREIGN KEY (actor_user_id) REFERENCES app_user(id) ON DELETE SET NULL;

ALTER TABLE reschedule_history DROP CONSTRAINT reschedule_history_actor_user_id_fkey;
ALTER TABLE reschedule_history ADD CONSTRAINT reschedule_history_actor_user_id_fkey
    FOREIGN KEY (actor_user_id) REFERENCES app_user(id) ON DELETE SET NULL;

ALTER TABLE reschedule_adjustment DROP CONSTRAINT reschedule_adjustment_actor_user_id_fkey;
ALTER TABLE reschedule_adjustment ADD CONSTRAINT reschedule_adjustment_actor_user_id_fkey
    FOREIGN KEY (actor_user_id) REFERENCES app_user(id) ON DELETE SET NULL;

ALTER TABLE early_checkout_history DROP CONSTRAINT early_checkout_history_actor_user_id_fkey;
ALTER TABLE early_checkout_history ADD CONSTRAINT early_checkout_history_actor_user_id_fkey
    FOREIGN KEY (actor_user_id) REFERENCES app_user(id) ON DELETE SET NULL;

CREATE TABLE privacy_erasure_log (
    id UUID PRIMARY KEY,
    bookings_anonymized INTEGER NOT NULL CHECK (bookings_anonymized >= 0),
    support_tickets_deleted INTEGER NOT NULL CHECK (support_tickets_deleted >= 0),
    notifications_deleted INTEGER NOT NULL CHECK (notifications_deleted >= 0),
    credentials_deleted INTEGER NOT NULL CHECK (credentials_deleted >= 0),
    completed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

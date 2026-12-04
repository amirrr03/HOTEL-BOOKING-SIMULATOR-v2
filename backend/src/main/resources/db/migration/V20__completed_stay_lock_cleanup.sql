ALTER TABLE physical_lock_action DROP CONSTRAINT physical_lock_action_reason_check;
ALTER TABLE physical_lock_action ADD CONSTRAINT physical_lock_action_reason_check
    CHECK (reason IN ('CUSTOMER_CANCELLED', 'HOTEL_CANCELLED', 'RESCHEDULED', 'EARLY_CHECKOUT', 'STAY_COMPLETED'));

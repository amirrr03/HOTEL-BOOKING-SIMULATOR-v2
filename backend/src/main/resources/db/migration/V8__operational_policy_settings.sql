CREATE TABLE operational_policy (
    id SMALLINT PRIMARY KEY CHECK(id=1),
    cash_hold_minutes INTEGER NOT NULL DEFAULT 120 CHECK(cash_hold_minutes BETWEEN 15 AND 1440),
    passcode_release_hours INTEGER NOT NULL DEFAULT 24 CHECK(passcode_release_hours BETWEEN 1 AND 72),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO operational_policy(id) VALUES(1);

ALTER TABLE operational_policy
    ADD COLUMN hotel_check_in_time TIME NOT NULL DEFAULT '15:00',
    ADD COLUMN hotel_check_out_time TIME NOT NULL DEFAULT '11:00';

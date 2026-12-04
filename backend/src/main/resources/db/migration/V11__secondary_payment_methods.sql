ALTER TABLE booking DROP CONSTRAINT booking_payment_method_check;
ALTER TABLE booking ADD CONSTRAINT booking_payment_method_check
    CHECK (payment_method IN ('GCASH','MAYA','GRABPAY','CARD','CASH'));

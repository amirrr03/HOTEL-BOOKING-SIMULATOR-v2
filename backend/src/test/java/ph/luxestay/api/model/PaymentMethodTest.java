package ph.luxestay.api.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PaymentMethodTest {
    @Test
    void onlineMethodsMapToPayMongoTypesAndCashHasNoGatewayType() {
        assertEquals("gcash", PaymentMethod.GCASH.payMongoType());
        assertEquals("paymaya", PaymentMethod.MAYA.payMongoType());
        assertEquals("grab_pay", PaymentMethod.GRABPAY.payMongoType());
        assertEquals("card", PaymentMethod.CARD.payMongoType());
        assertTrue(PaymentMethod.GCASH.isOnline());
        assertFalse(PaymentMethod.CASH.isOnline());
        assertThrows(IllegalStateException.class, PaymentMethod.CASH::payMongoType);
    }
}

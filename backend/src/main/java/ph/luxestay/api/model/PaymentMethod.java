package ph.luxestay.api.model;
public enum PaymentMethod {
    GCASH("gcash"), MAYA("paymaya"), GRABPAY("grab_pay"), CARD("card"), CASH(null);
    private final String payMongoType;
    PaymentMethod(String payMongoType){this.payMongoType=payMongoType;}
    public boolean isOnline(){return this!=CASH;}
    public String payMongoType(){if(!isOnline())throw new IllegalStateException("Cash has no PayMongo method type.");return payMongoType;}
}

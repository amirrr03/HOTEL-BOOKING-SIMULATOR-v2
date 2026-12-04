package ph.luxestay.api.service;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import ph.luxestay.api.config.PayMongoProperties;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import static org.junit.jupiter.api.Assertions.*;

class PayMongoGatewaySignatureTest {
    private static final String SECRET = "test-endpoint-signing-secret";
    private static final byte[] BODY = "{\"data\":{\"id\":\"evt_1\"}}".getBytes(StandardCharsets.UTF_8);

    private PayMongoGateway gateway() {
        PayMongoProperties properties = new PayMongoProperties();
        properties.setWebhookSecret(SECRET);
        return new PayMongoGateway(RestClient.builder().build(), properties);
    }

    @Test
    void verifiesTheCurrentRawBodySignature() throws Exception {
        String signature = hmac(BODY);
        assertTrue(gateway().verifySignature(BODY, signature));
    }

    @Test
    void verifiesLegacyTimestampedSignatureHeader() throws Exception {
        String timestamp = "1760000000";
        byte[] signed = (timestamp + ".").getBytes(StandardCharsets.UTF_8);
        byte[] input = new byte[signed.length + BODY.length];
        System.arraycopy(signed, 0, input, 0, signed.length);
        System.arraycopy(BODY, 0, input, signed.length, BODY.length);
        assertTrue(gateway().verifySignature(BODY, "t=" + timestamp + ",li=" + hmac(input)));
    }

    @Test
    void rejectsModifiedBodyAndMalformedSignature() throws Exception {
        byte[] modified = BODY.clone();
        modified[modified.length - 2] ^= 1;
        assertFalse(gateway().verifySignature(modified, hmac(BODY)));
        assertFalse(gateway().verifySignature(BODY, "not-a-signature"));
    }

    private static String hmac(byte[] input) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(input));
    }
}

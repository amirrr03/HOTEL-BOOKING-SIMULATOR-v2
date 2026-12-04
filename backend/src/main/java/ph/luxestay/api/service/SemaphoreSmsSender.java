package ph.luxestay.api.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import java.net.http.HttpClient;
import java.time.Duration;

@Service
public class SemaphoreSmsSender {
    private final String apiKey, senderName;
    private final ObjectMapper mapper;
    private final RestClient http;
    public SemaphoreSmsSender(ObjectMapper mapper,@Value("${app.semaphore.api-key:}") String apiKey,
                              @Value("${app.semaphore.sender-name:}") String senderName) {
        this.mapper=mapper; this.apiKey=apiKey; this.senderName=senderName;
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());factory.setReadTimeout(Duration.ofSeconds(10));
        this.http=RestClient.builder().requestFactory(factory).build();
    }
    public void send(String phone, String text) {
        if (apiKey.isBlank()) throw new IllegalStateException("SMS provider is not configured.");
        String normalized = phone.replaceAll("[\\s()-]", "");
        if (normalized.startsWith("09") && normalized.length()==11) normalized = "+63" + normalized.substring(1);
        if (normalized.startsWith("63") && !normalized.startsWith("+")) normalized = "+" + normalized;
        var form = new LinkedMultiValueMap<String,String>(); form.add("apikey",apiKey); form.add("number",normalized); form.add("message",text);
        if (!senderName.isBlank()) form.add("sendername",senderName);
        String response=http.post().uri("https://api.semaphore.co/api/v4/messages").contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(String.class);
        try {
            JsonNode result=mapper.readTree(response);
            if (!result.isArray() || result.isEmpty()) throw new IllegalStateException("SMS provider did not accept the message.");
            for (JsonNode message : result) if ("failed".equalsIgnoreCase(message.path("status").asText()) || "refunded".equalsIgnoreCase(message.path("status").asText()))
                throw new IllegalStateException("SMS provider did not accept the message.");
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("SMS provider returned an invalid response."); }
    }
}

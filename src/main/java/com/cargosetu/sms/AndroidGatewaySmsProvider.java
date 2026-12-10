package com.cargosetu.sms;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Sends SMS from an Android phone's own SIM through the open-source "SMS Gateway for Android"
 * app (https://github.com/capcom6/android-sms-gateway). For internal testing.
 * <ul>
 *   <li>Cloud mode (default URL): the phone keeps a connection to the gateway's cloud; works
 *       when the backend runs on a server and the phone is on home Wi-Fi or mobile data.</li>
 *   <li>Local mode: set app.sms.gateway.url=http://PHONE_IP:8080/message; backend and phone
 *       must share a network.</li>
 * </ul>
 * The gateway accepts the message and the phone sends it moments later.
 */
@Slf4j
@Component
public class AndroidGatewaySmsProvider implements SmsProvider {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper objectMapper;
    private final String url;
    private final String username;
    private final String password;

    public AndroidGatewaySmsProvider(ObjectMapper objectMapper,
                                     @Value("${app.sms.gateway.url:https://api.sms-gate.app/3rdparty/v1/message}") String url,
                                     @Value("${app.sms.gateway.username:}") String username,
                                     @Value("${app.sms.gateway.password:}") String password) {
        this.objectMapper = objectMapper;
        this.url = url;
        this.username = username;
        this.password = password;
    }

    @Override
    public String name() {
        return "android_gateway";
    }

    @Override
    public void send(String phoneE164, String text) throws SmsSendException {
        if (username.isBlank() || password.isBlank()) {
            throw new SmsSendException("SMS gateway username/password are not configured (SMS_GATEWAY_USERNAME, SMS_GATEWAY_PASSWORD)");
        }
        try {
            String body = objectMapper.writeValueAsString(Map.of(
                    "textMessage", Map.of("text", text),
                    "phoneNumbers", List.of(phoneE164)));
            String auth = Base64.getEncoder().encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Basic " + auth)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw new SmsSendException("SMS gateway answered HTTP " + response.statusCode() + ": " + abbreviate(response.body()));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SmsSendException("Interrupted while calling SMS gateway", e);
        } catch (SmsSendException e) {
            throw e;
        } catch (Exception e) {
            throw new SmsSendException("SMS gateway not reachable: " + e.getMessage(), e);
        }
    }

    private static String abbreviate(String s) {
        if (s == null) return "";
        return s.length() > 200 ? s.substring(0, 200) + "..." : s;
    }
}

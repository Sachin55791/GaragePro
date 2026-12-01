package com.garagepro.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.garagepro.domain.SlidingWindowLimiter;
import com.garagepro.exception.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AiService {
    private static final String SYSTEM_PROMPT = "You are GaragePro's automotive assistance helper. "
            + "Help customers understand vehicle symptoms, explain common vehicle issues, suggest which garage service to request "
            + "(battery, tyre, engine, brakes, towing, general servicing) and share basic maintenance tips. "
            + "Never advise unsafe roadside repairs, never claim a definitive remote diagnosis, and recommend a verified garage for anything safety critical. "
            + "Keep answers short and practical. Refuse requests unrelated to vehicles.";

    private static final String GEMINI_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent";
    private final SlidingWindowLimiter limiter;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    @Value("${GEMINI_API_KEY:${app.gemini.api-key:}}")
    private String apiKey;

    public AiService(@Value("${app.ai.max-requests-per-minute:12}") int perMinute) {
        this.limiter = new SlidingWindowLimiter(Math.max(1, perMinute), 60_000L);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
        this.objectMapper = new ObjectMapper();
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank() && !"not-configured".equalsIgnoreCase(apiKey.trim());
    }

    public Map<String, Object> ask(Long userId, String message) {
        String prompt = message == null ? "" : message.trim();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("aiConfigured", isConfigured());

        if (prompt.isEmpty()) {
            res.put("reply", "Please describe the vehicle issue or maintenance question you have.");
            res.put("source", "none");
            return res;
        }

        if (!limiter.tryAcquire("user-" + userId, System.currentTimeMillis())) {
            throw new TooManyRequestsException("You are sending questions too quickly. Please wait a moment.");
        }

        if (!isConfigured()) {
            res.put("reply", fallbackGuidance(prompt)
                    + "\n\n(AI answers are switched off because GEMINI_API_KEY is not configured on the server. This is general checklist guidance.)");
            res.put("source", "fallback");
            return res;
        }

        try {
            Map<String, Object> payload = Map.of(
                    "systemInstruction", Map.of(
                            "parts", List.of(Map.of("text", SYSTEM_PROMPT))
                    ),
                    "contents", List.of(
                            Map.of("parts", List.of(Map.of("text", prompt)))
                    )
            );
            String requestBody = objectMapper.writeValueAsString(payload);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(GEMINI_URL))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey.trim())
                    .timeout(Duration.ofSeconds(30))
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                System.err.println("[GaragePro AI] HTTP Status: " + response.statusCode());
                System.err.println("[GaragePro AI] Response Body: " + response.body());

                if (response.statusCode() == 401 || response.statusCode() == 403) {
                    res.put("reply", "The configured AI API key was rejected by the provider. " + fallbackGuidance(prompt));
                } else if (response.statusCode() == 429) {
                    res.put("reply", "The AI service is rate-limited or out of quota right now. " + fallbackGuidance(prompt));
                } else {
                    res.put("reply", "The AI service is temporarily unavailable. " + fallbackGuidance(prompt));
                }
                res.put("source", "fallback");
                return res;
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode textNode = root.path("candidates").path(0).path("content").path("parts").path(0).path("text");
            String answer = textNode.isMissingNode() ? null : textNode.asText();

            if (answer == null || answer.isBlank()) {
                System.err.println("[GaragePro AI] Empty answer from Gemini: " + response.body());
                res.put("reply", fallbackGuidance(prompt));
                res.put("source", "fallback");
            } else {
                res.put("reply", answer.trim());
                res.put("source", "ai");
            }
        } catch (Exception ex) {
            System.err.println("[GaragePro AI] Exception: " + ex.getClass().getName() + " -> " + ex.getMessage());
            ex.printStackTrace();
            res.put("reply", "The AI service is temporarily unavailable. " + fallbackGuidance(prompt));
            res.put("source", "fallback");
        }
        return res;
    }

    private String fallbackGuidance(String q) {
        String lower = q.toLowerCase();
        if (lower.contains("start") || lower.contains("battery") || lower.contains("click")) {
            return "A clicking sound or slow crank usually points to a weak battery or loose terminals. Request Battery / Jump-Start assistance and move the vehicle to a safe spot.";
        }
        if (lower.contains("tyre") || lower.contains("tire") || lower.contains("puncture") || lower.contains("flat")) {
            return "For a flat or damaged tyre, pull over safely away from traffic and request Tyre Puncture assistance, or Towing if you have no spare.";
        }
        if (lower.contains("brake") || lower.contains("grind") || lower.contains("squeal")) {
            return "Brake grinding or a soft pedal is a safety issue. Avoid driving and book a Brake Inspection with a verified garage.";
        }
        if (lower.contains("overheat") || lower.contains("smoke") || lower.contains("coolant") || lower.contains("steam")) {
            return "If the temperature gauge is high or steam appears, stop safely, switch off the engine, let it cool before opening any cap, and request Roadside Assistance or Towing.";
        }
        return "Tell me your vehicle make/model, any warning lights, and when the problem happens. You can then search approved garages near you and request roadside assistance or a workshop visit.";
    }
}
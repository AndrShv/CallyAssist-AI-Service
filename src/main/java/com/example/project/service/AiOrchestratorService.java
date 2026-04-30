package com.example.project.service;

import com.example.project.cache.AiCacheService;
import com.example.project.cache.EventCacheService;
import com.example.project.clients.CalendarClient;
import com.example.project.dto.CalendarEventDto;
import com.example.project.enums.EventStatus;
import com.example.project.enums.EventType;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.genai.Client;
import com.google.genai.types.GenerateContentResponse;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiOrchestratorService {

    private final ObjectMapper objectMapper;
    private final AiCacheService aiCacheService;
    private final EventCacheService eventCacheService;
    private final ChatRedisService chatRedisService;
    private final AiPostProcessingService postProcessingService;
    private final CalendarClient calendarClient;
    private final ChatHistoryService chatHistoryService;
    private final ExecutorService executor;


    //TODO  https://developers.google.com/oauthplayground -> ввести  https://www.googleapis.com/auth/calendar.events и получить  Access Token,
    @Value("${google.calendar.token}")
    private String googleToken;

    @Value("${gemini.api.key}")
    private String apiKey;

    public String processRequest(String userMessage, UUID userId) {
        log.info("AI processing for user: {}", userId);

        chatRedisService.addUserMessage(userId, userMessage);

        // ── Кэш ответа ────────────────────────────────────────────
        String cachedAi = aiCacheService.getCachedResponse(userMessage);
        if (cachedAi != null) {
            log.info("⚡ AI CACHE HIT");
            return cachedAi;
        }

        // ── Достаём JWT ДО async — пока в основном HTTP-потоке ────
        final String authHeader = extractAuthHeader();
        if (authHeader == null) {
            log.warn("No Authorization header found in current request");
        }

        String systemPrompt = """
                Ты — AI-ассистент Cally.
 
                Формат ответа:
 
                Если команда:
                {
                  "isCommand": true,
                  "reply": "...",
                  "eventData": {
                    "title": "...",
                    "description": "...",
                    "startTime": "YYYY-MM-DDTHH:mm:ss",
                    "endTime": "YYYY-MM-DDTHH:mm:ss",
                    "participantsEmails": ["email1@example.com"]
                  }
                }
 
                Если нет:
                { "isCommand": false, "reply": "..." }
 
                Текущее время: """ + LocalDateTime.now();

        try {
            Client client = Client.builder().apiKey(apiKey).build();

            String context = buildContext(userId);

            GenerateContentResponse response = client.models.generateContent(
                    "gemini-2.5-flash",
                    systemPrompt + "\n\nCHAT HISTORY:\n" + context + "\n\nUser: " + userMessage,
                    null
            );

            AiDecision decision = objectMapper.readValue(
                    cleanJson(response.text()),
                    AiDecision.class
            );

            if (decision == null) {
                return "Cally не смогла разобрать запрос.";
            }

            String reply = decision.getReply();

            aiCacheService.cacheResponse(userMessage, reply);
            chatRedisService.addAiMessage(userId, reply);
            chatHistoryService.save(userId, userMessage, reply);

            // ── Нет команды — просто возвращаем ответ ─────────────
            if (!decision.isCommand() || decision.getEventData() == null) {
                return reply;
            }

            // ── Есть команда — создаём событие ────────────────────
            CalendarEventDto dto = decision.getEventData();
            dto.setUserId(userId);
            dto.setEventStatus(EventStatus.PLANNED);
            dto.setEventType(EventType.TASK);
            dto.setGoogleAccessToken(googleToken);

            CalendarEventDto cachedEvent = eventCacheService.get(userId, dto);
            if (cachedEvent != null) {
                log.info("⚡ EVENT CACHE HIT - skipping creation");
                return reply;
            }

            CompletableFuture.runAsync(() -> {
                try {
                    log.info("🚀 Creating event async: {}", dto.getTitle());

                    postProcessingService.process(dto, userMessage);

                    if (authHeader != null) {
                        calendarClient.createEvent(dto);
                    } else {
                        log.error("❌ Cannot create calendar event — no auth token available");
                        return;
                    }

                    eventCacheService.save(userId, dto);

                    log.info("✅ Event created successfully: {}", dto.getTitle());

                } catch (Exception e) {
                    log.error("❌ Event creation error: {}", e.getMessage(), e);
                }
            }, executor);

            return reply;

        } catch (Exception e) {
            log.error("AI ERROR", e);
            return "Извини, техническая ошибка.";
        }
    }

    // ── Helpers ────────────────────────────────────────────────────

    /**
     * Извлекает Authorization заголовок из текущего HTTP запроса.
     * Вызывать ТОЛЬКО из основного HTTP-потока, не из async!
     *
     * @return полный заголовок "Bearer eyJ..." или null
     */
    private String extractAuthHeader() {
        try {
            ServletRequestAttributes attrs =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();

            if (attrs == null) {
                log.warn("RequestContextHolder is empty — cannot extract token");
                return null;
            }

            String auth = attrs.getRequest().getHeader("Authorization");

            if (auth != null && auth.startsWith("Bearer ")) {
                log.debug("JWT token extracted successfully");
                return auth;
            }

            return null;

        } catch (Exception e) {
            log.error("Failed to extract auth header: {}", e.getMessage());
            return null;
        }
    }

    private String buildContext(UUID userId) {
        List<Object> messages = chatRedisService.getLastMessages(userId);
        if (messages == null || messages.isEmpty()) return "";
        return messages.stream()
                .map(Object::toString)
                .reduce((a, b) -> a + "\n" + b)
                .orElse("");
    }

    private String cleanJson(String raw) {
        if (raw == null) return "{}";
        return raw
                .replaceAll("(?s)```json(.*?)```", "$1")
                .replaceAll("```", "")
                .trim();
    }

    @Data
    private static class AiDecision {
        @JsonProperty("isCommand")
        private boolean isCommand;
        private String reply;
        private CalendarEventDto eventData;
    }
}
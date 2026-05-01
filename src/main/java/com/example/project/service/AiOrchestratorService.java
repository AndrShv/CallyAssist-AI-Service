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

        String cachedAi = aiCacheService.getCachedResponse(userMessage);
        if (cachedAi != null) {
            log.info("⚡ AI CACHE HIT");
            return cachedAi;
        }

        String headerFromRequest = extractAuthHeader();
        final String authHeader = (headerFromRequest != null)
                ? headerFromRequest
                : (googleToken != null ? (googleToken.startsWith("Bearer ") ? googleToken : "Bearer " + googleToken) : null);

        if (authHeader == null) {
            log.warn("⚠️ No authentication token available (request header and config are empty)");
        }

        String systemPrompt = """
        Ты — AI-ассистент Cally. Ты управляешь календарем.
        ОБЯЗАТЕЛЬНО ОТВЕЧАЙ ТОЛЬКО В ФОРМАТЕ JSON.
        
        ПРАВИЛА ЗАПОЛНЕНИЯ ПОЛЕЙ:
        1. Если пользователь не указал тему (title) или сказал что "темы нет", ПРИДУМАЙ её сам на основе контекста, 
           например: "Встреча [Дата]", "Разговор с мамой" или "Событие [Время]". Поле title НЕ должно быть null.
        2. Если пользователь говорит "создай" — всегда используй action: CREATE. 
           Не пытайся обновить старые события, если нет явной просьбы "изменить" или "перенести" существующее.
        
        Доступные действия (action):
        - CREATE: создать новое событие.
        - UPDATE: изменить (нужен eventId).
        - DELETE: удалить (нужен eventId).

        Формат ответа:
        {
          "isCommand": true,
          "action": "CREATE",
          "eventId": "UUID",
          "reply": "Твой ответ пользователю здесь",
          "eventData": { "title": "...", "startTime": "...", "endTime": "...", ... }
        }
        Если ты просто общаешься:
        { "isCommand": false, "reply": "Текст" }

        Текущее время: """ + LocalDateTime.now();

        try {
            Client client = Client.builder().apiKey(apiKey).build();
            String context = buildContext(userId, authHeader);

            GenerateContentResponse response = client.models.generateContent(
                    "gemini-2.5-flash",
                    systemPrompt + "\n\n" + context + "\n\nUser: " + userMessage,
                    null
            );

            String rawText = cleanJson(response.text());

            AiDecision decision;
            try {
                decision = objectMapper.readValue(rawText, AiDecision.class);
            } catch (Exception jsonEx) {
                log.warn("AI returned non-JSON response. Raw text: {}", rawText);
                decision = new AiDecision();
                decision.setCommand(false);
                decision.setReply(rawText);
            }

            String reply = decision.getReply();
            if (reply == null || reply.isBlank()) reply = "Я обработал ваш запрос.";

            aiCacheService.cacheResponse(userMessage, reply);
            chatRedisService.addAiMessage(userId, reply);
            chatHistoryService.save(userId, userMessage, reply);

            if (!decision.isCommand()) {
                return reply;
            }

            AiDecision finalDecision = decision;
            CompletableFuture.runAsync(() -> {
                try {
                    if (authHeader == null) {
                        log.error("❌ Cannot execute command: No auth token found anywhere");
                        return;
                    }

                    String action = finalDecision.getAction();
                    if (action == null) return;

                    switch (action.toUpperCase()) {
                        case "DELETE" -> {
                            if (finalDecision.getEventId() != null) {
                                calendarClient.deleteEvent(authHeader, UUID.fromString(finalDecision.getEventId()));
                                log.info("✅ Event deleted: {}", finalDecision.getEventId());
                            }
                        }
                        case "UPDATE" -> {
                            if (finalDecision.getEventId() != null && finalDecision.getEventData() != null) {
                                CalendarEventDto updateDto = finalDecision.getEventData();
                                updateDto.setId(UUID.fromString(finalDecision.getEventId()));
                                calendarClient.updateEvent(authHeader, updateDto);
                                log.info("✅ Event updated: {}", finalDecision.getEventId());
                            }
                        }
                        case "CREATE" -> {
                            if (finalDecision.getEventData() != null) {
                                CalendarEventDto dto = finalDecision.getEventData();
                                dto.setUserId(userId);

                                if (dto.getTitle() == null || dto.getTitle().isBlank()) {
                                    String generatedTitle = "Событие " + LocalDateTime.now().toLocalDate();
                                    dto.setTitle(generatedTitle);
                                    log.info("Empty title replaced with: {}", generatedTitle);
                                }

                                calendarClient.createEvent(authHeader, dto);
                                log.info("✅ Event created: {}", dto.getTitle());
                            }
                        }
                    }
                } catch (Exception e) {
                    log.error("❌ Async Command Error: {}", e.getMessage());
                }
            }, executor);

            return reply;

        } catch (Exception e) {
            log.error("CRITICAL AI ERROR", e);
            return "Извини, возникла техническая ошибка при обработке запроса.";
        }
    }
    // ── Helpers ────────────────────────────────────────────────────

    /**
     * Извлекает Authorization заголовок из текущего HTTP запроса.
     * Вызывать ТОЛЬКО из основного HTTP-потока, не из async!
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
                return auth; // возвращаем полный "Bearer eyJ..."
            }

            return null;

        } catch (Exception e) {
            log.error("Failed to extract auth header: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Строит контекст для Gemini: история чата + текущие события пользователя.
     * authHeader нужен для getMyEvents() т.к. тоже вызывается из основного потока.
     */
    private String buildContext(UUID userId, String authHeader) {
        List<Object> messages = chatRedisService.getLastMessages(userId);
        String history = (messages != null) ? messages.toString() : "";

        String currentEventsJson = "";
        try {
            if (authHeader != null) {
                // Передаём authHeader явно
                List<CalendarEventDto> myEvents = calendarClient.getMyEvents(authHeader);

                if (myEvents != null && !myEvents.isEmpty()) {
                    currentEventsJson = "\nCURRENT USER EVENTS (JSON):\n"
                            + objectMapper.writeValueAsString(myEvents);
                } else {
                    currentEventsJson = "\nCURRENT USER EVENTS: No events found.";
                }
            } else {
                currentEventsJson = "\nCURRENT USER EVENTS: Data unavailable (no auth).";
            }
        } catch (Exception e) {
            log.error("Failed to fetch events for AI context: {}", e.getMessage());
            currentEventsJson = "\nCURRENT USER EVENTS: Data unavailable.";
        }

        return "CHAT HISTORY:\n" + history + "\n" + currentEventsJson;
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
        private String action;
        private String eventId;
        private String reply;
        private CalendarEventDto eventData;
    }
}
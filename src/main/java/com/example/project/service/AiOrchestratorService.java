package com.example.project.service;

import com.example.project.cache.AiCacheService;
import com.example.project.cache.EventCacheService;
import com.example.project.clients.CalendarClient;
import com.example.project.dto.CalendarEventDto;
import com.example.project.enums.EventStatus;
import com.example.project.enums.EventType;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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
import java.util.ArrayList;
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
// TODO https://developers.google.com/oauthplayground/ -> https://www.googleapis.com/auth/calendar.events -> получаешь токен 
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

        final String authHeader = extractAuthHeader();
        if (authHeader == null) {
            log.warn("⚠️ No Authorization header — calendar sync will use google token");
        }

        String systemPrompt = """
                Ты — AI-ассистент Cally. Управляешь календарём пользователя.
                
                КРИТИЧЕСКИ ВАЖНО: Возвращай ТОЛЬКО чистый JSON без markdown, без ```json, без пояснений.
                
                Правила:
                1. Поле "participantsEmails" ВСЕГДА массив строк: ["email@test.com"] или []. Никогда не строка.
                2. Поле "title" НИКОГДА не может быть null. Придумай название сам если не указано.
                3. "endTime" = startTime + duration. Если сказано "на 2 часа с 14:00" → endTime = "16:00:00".
                4. "duration" = разница в минутах между startTime и endTime.
                5. Если пользователь говорит "создай" → action = "CREATE" всегда.
                6. Для UPDATE/DELETE → нужен eventId из списка событий пользователя.
                
                Формат для команд:
                {
                  "isCommand": true,
                  "action": "CREATE",
                  "eventId": null,
                  "reply": "Текст ответа пользователю",
                  "eventData": {
                    "title": "Название встречи",
                    "description": "Описание",
                    "startTime": "2026-05-03T14:00:00",
                    "endTime": "2026-05-03T15:00:00",
                    "duration": 60.0,
                    "participantsEmails": ["email@example.com"],
                    "timezone": "Europe/Kyiv"
                  }
                }
                
                Формат для обычного ответа:
                { "isCommand": false, "reply": "Твой ответ" }
                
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
            log.debug("Gemini raw response: {}", rawText);

            AiDecision decision = parseDecision(rawText);

            String reply = decision.getReply();
            if (reply == null || reply.isBlank()) {
                reply = "Понял, обрабатываю ваш запрос.";
            }

            aiCacheService.cacheResponse(userMessage, reply);
            chatRedisService.addAiMessage(userId, reply);
            chatHistoryService.save(userId, userMessage, reply);

            if (!decision.isCommand()) {
                return reply;
            }

            final AiDecision finalDecision = decision;
            final String finalReply = reply;

            CompletableFuture.runAsync(() -> {
                try {
                    String action = finalDecision.getAction();
                    if (action == null) {
                        log.warn("Action is null in decision");
                        return;
                    }

                    switch (action.toUpperCase()) {

                        case "DELETE" -> {
                            String eventId = finalDecision.getEventId();
                            if (eventId == null || eventId.isBlank()) {
                                log.error("❌ DELETE: eventId is missing");
                                return;
                            }
                            log.info("🗑️ Deleting event: {}", eventId);
                            calendarClient.deleteEvent(authHeader, UUID.fromString(eventId));
                            log.info("✅ Event deleted: {}", eventId);
                        }

                        case "UPDATE" -> {
                            String eventId = finalDecision.getEventId();
                            CalendarEventDto updateDto = finalDecision.getEventData();
                            if (eventId == null || updateDto == null) {
                                log.error("❌ UPDATE: eventId or eventData is missing");
                                return;
                            }
                            updateDto.setId(UUID.fromString(eventId));
                            log.info("✏️ Updating event: {}", eventId);
                            calendarClient.updateEvent(authHeader, updateDto);
                            log.info("✅ Event updated: {}", eventId);
                        }

                        case "CREATE" -> {
                            CalendarEventDto dto = finalDecision.getEventData();
                            if (dto == null) {
                                log.error("❌ CREATE: eventData is null");
                                return;
                            }

                            dto.setUserId(userId);
                            if (dto.getEventStatus() == null) dto.setEventStatus(EventStatus.PLANNED);
                            if (dto.getEventType() == null) dto.setEventType(EventType.TASK);
                            if (dto.getTimezone() == null) dto.setTimezone("Europe/Kyiv");
                            if (dto.getTitle() == null || dto.getTitle().isBlank()) {
                                dto.setTitle("Встреча " + LocalDateTime.now().toLocalDate());
                            }

                            if (dto.getEndTime() == null && dto.getStartTime() != null && dto.getDuration() != null) {
                                dto.setEndTime(dto.getStartTime().plusMinutes(dto.getDuration().longValue()));
                                log.info("Computed endTime: {}", dto.getEndTime());
                            }

                            if (dto.getParticipantsEmails() == null) {
                                dto.setParticipantsEmails(new ArrayList<>());
                            }

                            if (googleToken != null && !googleToken.isBlank()) {
                                dto.setGoogleAccessToken(googleToken);
                            }

                            CalendarEventDto cached = eventCacheService.get(userId, dto);
                            if (cached != null) {
                                log.info("⚡ EVENT CACHE HIT - skipping");
                                return;
                            }

                            log.info("📅 Creating event: title={}, start={}, end={}, participants={}",
                                    dto.getTitle(), dto.getStartTime(), dto.getEndTime(),
                                    dto.getParticipantsEmails());

                            postProcessingService.process(dto, userMessage);
                            calendarClient.createEvent(authHeader, dto);
                            eventCacheService.save(userId, dto);

                            log.info("✅ Event created: {}", dto.getTitle());
                        }

                        default -> log.warn("Unknown action: {}", action);
                    }

                } catch (Exception e) {
                    log.error("❌ Async Command Error [{}]: {}", finalDecision.getAction(), e.getMessage(), e);
                }
            }, executor);

            return reply;

        } catch (Exception e) {
            log.error("CRITICAL AI ERROR", e);
            return "Извини, возникла техническая ошибка.";
        }
    }

    // ── Helpers ────────────────────────────────────────────────────


    private AiDecision parseDecision(String rawText) {
        try {
            AiDecision decision = objectMapper.readValue(rawText, AiDecision.class);
            return decision;
        } catch (Exception e) {
            log.warn("Standard parse failed: {}. Trying lenient parse.", e.getMessage());
            try {
                @SuppressWarnings("unchecked")
                java.util.Map<String, Object> map = objectMapper.readValue(rawText, java.util.Map.class);

                AiDecision decision = new AiDecision();
                decision.setCommand(Boolean.TRUE.equals(map.get("isCommand")));
                decision.setAction(map.get("action") != null ? map.get("action").toString() : null);
                decision.setEventId(map.get("eventId") != null ? map.get("eventId").toString() : null);
                decision.setReply(map.get("reply") != null ? map.get("reply").toString() : null);

                // Парсим eventData если есть
                if (map.get("eventData") instanceof java.util.Map) {
                    @SuppressWarnings("unchecked")
                    java.util.Map<String, Object> eventMap = (java.util.Map<String, Object>) map.get("eventData");
                    CalendarEventDto dto = new CalendarEventDto();

                    dto.setTitle(getString(eventMap, "title"));
                    dto.setDescription(getString(eventMap, "description"));
                    dto.setTimezone(getString(eventMap, "timezone"));

                    if (eventMap.get("startTime") != null) {
                        dto.setStartTime(LocalDateTime.parse(eventMap.get("startTime").toString()));
                    }
                    if (eventMap.get("endTime") != null) {
                        dto.setEndTime(LocalDateTime.parse(eventMap.get("endTime").toString()));
                    }
                    if (eventMap.get("duration") instanceof Number n) {
                        dto.setDuration(n.doubleValue());
                    }

                    // participantsEmails — может быть строкой или массивом
                    Object emails = eventMap.get("participantsEmails");
                    if (emails instanceof List<?> list) {
                        dto.setParticipantsEmails(list.stream().map(Object::toString).toList());
                    } else if (emails instanceof String s && !s.isBlank()) {
                        dto.setParticipantsEmails(List.of(s));
                    } else {
                        dto.setParticipantsEmails(new ArrayList<>());
                    }

                    decision.setEventData(dto);
                }

                return decision;

            } catch (Exception e2) {
                log.error("Lenient parse also failed: {}", e2.getMessage());
                // Возвращаем просто текстовый ответ
                AiDecision fallback = new AiDecision();
                fallback.setCommand(false);
                fallback.setReply(rawText.length() > 200 ? rawText.substring(0, 200) + "..." : rawText);
                return fallback;
            }
        }
    }

    private String getString(java.util.Map<String, Object> map, String key) {
        Object val = map.get(key);
        return val != null ? val.toString() : null;
    }

    private String extractAuthHeader() {
        try {
            ServletRequestAttributes attrs =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs == null) return null;
            String auth = attrs.getRequest().getHeader("Authorization");
            return (auth != null && auth.startsWith("Bearer ")) ? auth : null;
        } catch (Exception e) {
            log.error("Failed to extract auth header: {}", e.getMessage());
            return null;
        }
    }

    private String buildContext(UUID userId, String authHeader) {
        List<Object> messages = chatRedisService.getLastMessages(userId);
        String history = (messages != null) ? messages.toString() : "";

        String eventsJson = "";
        try {
            if (authHeader != null) {
                List<CalendarEventDto> myEvents = calendarClient.getMyEvents(authHeader);
                if (myEvents != null && !myEvents.isEmpty()) {
                    eventsJson = "\nCURRENT USER EVENTS (JSON):\n"
                            + objectMapper.writeValueAsString(myEvents);
                } else {
                    eventsJson = "\nCURRENT USER EVENTS: No events found.";
                }
            } else {
                eventsJson = "\nCURRENT USER EVENTS: Data unavailable.";
            }
        } catch (Exception e) {
            log.error("Failed to fetch events: {}", e.getMessage());
            eventsJson = "\nCURRENT USER EVENTS: Data unavailable.";
        }

        return "CHAT HISTORY:\n" + history + "\n" + eventsJson;
    }

    private String cleanJson(String raw) {
        if (raw == null) return "{}";
        return raw
                .replaceAll("(?s)```json(.*?)```", "$1")
                .replaceAll("```", "")
                .trim();
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class AiDecision {
        @JsonProperty("isCommand")
        private boolean isCommand;
        private String action;
        private String eventId;
        private String reply;
        private CalendarEventDto eventData;
    }
}
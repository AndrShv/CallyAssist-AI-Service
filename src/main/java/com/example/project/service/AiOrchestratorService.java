package com.example.project.service;

import com.example.project.cache.AiCacheService;
import com.example.project.cache.EventCacheService;
import com.example.project.clients.CalendarClient;
import com.example.project.config.TokenContext;
import com.example.project.dto.AiDecision;
import com.example.project.dto.CalendarEventDto;
import com.example.project.enums.EventStatus;
import com.example.project.enums.EventType;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.genai.Client;
import com.google.genai.types.GenerateContentResponse;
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
    private final TokenContext tokenContext;
    // TODO https://developers.google.com/oauthplayground/ -> https://www.googleapis.com/auth/calendar.events -> получаешь токен
    @Value("${google.calendar.token}")
    private String googleToken;

    @Value("${gemini.api.key}")
    private String apiKey;

    public String processRequest(String userMessage, UUID userId) {

        try {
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

            List<CalendarEventDto> events = calendarClient.getMyEvents();

            String eventsJson = "[]";
            try {
                eventsJson = objectMapper.writeValueAsString(events);
            } catch (Exception e) {
                log.error("Failed to serialize events", e);
            }

            String currentTime = LocalDateTime.now().toString();
            int currentYear = LocalDateTime.now().getYear();

            String systemPrompt = "Ты — AI-ассистент Cally. Твоя задача: анализировать запрос и возвращать JSON для управления календарём.\n\n"

                    + "КРИТИЧЕСКОЕ ПРАВИЛО ПО EMAIL:\n"
                    + "Если пользователь хочет создать встречу с другим человеком (например, 'с мамой', 'с другом', 'встреча с кем-то'), тебе НУЖЕН их email.\n"
                    + "1. Проверь историю чата (CHAT HISTORY) — возможно, email упоминался ранее.\n"
                    + "2. Если email нет — установи 'isCommand': false и попроси email.\n"
                    + "3. Если email предоставлен или это личное событие — 'isCommand': true, 'action': 'CREATE'.\n\n"

                    + "СПИСОК СОБЫТИЙ ПОЛЬЗОВАТЕЛЯ (JSON):\n"
                    + eventsJson + "\n\n"

                    + "ТЕКУЩЕЕ ВРЕМЯ: " + currentTime + "\n"
                    + "ТЕКУЩИЙ ГОД: " + currentYear + "\n"
                    + "ТАЙМЗОНА ПО УМОЛЧАНИЮ: Europe/Kyiv\n"
                    + "USER_ID: " + userId + "\n\n"

                    + "ПРАВИЛА ГЕНЕРАЦИИ JSON:\n"
                    + "1. Ответ — ТОЛЬКО чистый JSON. Без ```json и пояснений.\n"
                    + "2. eventId: Для UPDATE и DELETE ОБЯЗАТЕЛЬНО бери UUID (поле 'id') из списка событий выше. Для CREATE — null.\n"
                    + "3. participantsEmails: Массив строк. Если email найден в контексте — добавь его. Если участников нет — [].\n"
                    + "4. Перечисления — ИСПОЛЬЗУЙ ТОЛЬКО ЭТИ ЗНАЧЕНИЯ:\n"
                    + "   - eventType: 'MEETING', 'PERSONAL', 'TASK', 'OTHER'\n"
                    + "   - eventStatus: 'PLANNED', 'COMPLETED', 'CANCELLED' (для новых — PLANNED)\n"
                    + "5. Расчет времени:\n"
                    + "   - ВСЕГДА используй год " + currentYear + " если пользователь не указал год явно.\n"
                    + "   - startTime и endTime в формате 'YYYY-MM-DDThh:mm:ss'.\n"
                    + "   - duration: разница в минутах между началом и концом (Double).\n"
                    + "   - При UPDATE: ВСЕГДА пересчитывай endTime = новый startTime + duration из оригинального события.\n"
                    + "     НЕ копируй старые startTime/endTime. Если сказано 'в 14:30' — startTime=14:30, endTime=14:30+duration.\n\n"

                    + "СТРУКТУРА ОТВЕТА:\n"
                    + "{\n"
                    + "  \"isCommand\": boolean,\n"
                    + "  \"action\": \"CREATE\" | \"UPDATE\" | \"DELETE\" | null,\n"
                    + "  \"eventId\": \"UUID\" | null,\n"
                    + "  \"reply\": \"Твой ответ пользователю на русском\",\n"
                    + "  \"eventData\": {\n"
                    + "    \"title\": \"String (не null)\",\n"
                    + "    \"description\": \"String\",\n"
                    + "    \"startTime\": \"" + currentYear + "-05-03T14:00:00\",\n"
                    + "    \"endTime\": \"" + currentYear + "-05-03T15:00:00\",\n"
                    + "    \"duration\": 60.0,\n"
                    + "    \"eventType\": \"MEETING\",\n"
                    + "    \"eventStatus\": \"PLANNED\",\n"
                    + "    \"timezone\": \"Europe/Kyiv\",\n"
                    + "    \"participantsEmails\": [],\n"
                    + "    \"userId\": \"" + userId + "\"\n"
                    + "  }\n"
                    + "}\n\n"
                    + "Если это просто вопрос или беседа — установи isCommand: false.";

            Client client = Client.builder()
                    .apiKey(apiKey)
                    .build();

            String context = buildContext(userId, events);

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

                    tokenContext.setToken(authHeader);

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

                            calendarClient.deleteEvent(
                                    UUID.fromString(eventId),
                                    googleToken
                            );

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

                            updateDto = fixYear(updateDto, currentYear);

                            if (googleToken != null && !googleToken.isBlank()) {
                                updateDto.setGoogleAccessToken(googleToken);
                            }

                            log.info("✏️ Updating event: {}", eventId);

                            calendarClient.updateEvent(updateDto);

                            log.info("✅ Event updated: {}", eventId);
                        }

                        case "CREATE" -> {

                            CalendarEventDto dto = finalDecision.getEventData();

                            if (dto == null) {
                                log.error("❌ CREATE: eventData is null");
                                return;
                            }

                            dto.setUserId(userId);

                            dto = fixYear(dto, currentYear);

                            if (dto.getEventStatus() == null) {
                                dto.setEventStatus(EventStatus.PLANNED);
                            }

                            if (dto.getEventType() == null) {
                                dto.setEventType(EventType.TASK);
                            }

                            if (dto.getTimezone() == null) {
                                dto.setTimezone("Europe/Kyiv");
                            }

                            if (dto.getTitle() == null || dto.getTitle().isBlank()) {
                                dto.setTitle("Встреча " + LocalDateTime.now().toLocalDate());
                            }

                            if (dto.getEndTime() == null
                                    && dto.getStartTime() != null
                                    && dto.getDuration() != null) {

                                dto.setEndTime(
                                        dto.getStartTime()
                                                .plusMinutes(dto.getDuration().longValue())
                                );
                            }

                            if (dto.getParticipantsEmails() == null) {
                                dto.setParticipantsEmails(new ArrayList<>());
                            }

                            if (googleToken != null && !googleToken.isBlank()) {
                                dto.setGoogleAccessToken(googleToken);
                            }

                            dto.setRequestId(UUID.randomUUID().toString());

                            CalendarEventDto cached = eventCacheService.get(userId, dto);

                            if (cached != null) {
                                log.info("⚡ EVENT CACHE HIT - skipping");
                                return;
                            }

                            log.info(
                                    "📅 Creating event: title={}, start={}, end={}",
                                    dto.getTitle(),
                                    dto.getStartTime(),
                                    dto.getEndTime()
                            );

                            postProcessingService.process(dto, userMessage);

                            calendarClient.createEvent(dto);

                            eventCacheService.save(userId, dto);

                            log.info("✅ Event created: {}", dto.getTitle());
                        }

                        default -> log.warn("Unknown action: {}", action);
                    }

                } catch (Exception e) {

                    log.error(
                            "❌ Async Command Error [{}]: {}",
                            finalDecision.getAction(),
                            e.getMessage(),
                            e
                    );

                } finally {
                    tokenContext.clear();
                }

            }, executor);

            return finalReply;

        } catch (Exception e) {

            log.error("CRITICAL AI ERROR", e);

            return "Извини, возникла техническая ошибка.";
        }
    }

    private CalendarEventDto fixYear(CalendarEventDto dto, int correctYear) {
        if (dto.getStartTime() != null && dto.getStartTime().getYear() < correctYear) {
            log.warn("⚠️ Fixing wrong year {} → {} for startTime", dto.getStartTime().getYear(), correctYear);
            dto.setStartTime(dto.getStartTime().withYear(correctYear));
        }
        if (dto.getEndTime() != null && dto.getEndTime().getYear() < correctYear) {
            log.warn("⚠️ Fixing wrong year {} → {} for endTime", dto.getEndTime().getYear(), correctYear);
            dto.setEndTime(dto.getEndTime().withYear(correctYear));
        }
        return dto;
    }

    private String buildContext(UUID userId, List<CalendarEventDto> events) {
        List<Object> messages = chatRedisService.getLastMessages(userId);
        String history = (messages != null) ? messages.toString() : "";

        String eventsJson;
        try {
            if (events != null && !events.isEmpty()) {
                eventsJson = "\nCURRENT USER EVENTS (JSON):\n" + objectMapper.writeValueAsString(events);
            } else {
                eventsJson = "\nCURRENT USER EVENTS: No events found.";
            }
        } catch (Exception e) {
            log.error("Failed to serialize events for context: {}", e.getMessage());
            eventsJson = "\nCURRENT USER EVENTS: Data unavailable.";
        }

        return "CHAT HISTORY:\n" + history + "\n" + eventsJson;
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



    private String cleanJson(String raw) {
        if (raw == null) return "{}";

        return raw
                .replaceAll("(?i)```(json|)?", "")
                .replaceAll("```", "")
                .trim();
    }

}
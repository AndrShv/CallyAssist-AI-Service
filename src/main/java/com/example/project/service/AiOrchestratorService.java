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

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiOrchestratorService {

    private final ObjectMapper objectMapper;
    private final AiPostProcessingService postProcessingService;
    private final CalendarClient calendarClient;
    private final Executor executor;
    private final AiCacheService aiCacheService;
    private final EventCacheService eventCacheService;

    //TODO заменять токен по его истечению
    //TODO Зайти Google OAuth2 Playground -> вставить в поиск https://www.googleapis.com/auth/calendar.events -> получить токен.
    @Value("${google.calendar.test-token}")
    private String testGoogleToken;

    @Value("${gemini.api.key}")
    private String apiKey;

    public String processRequest(String userMessage, UUID userId) {

        log.info("AI Orchestrator processing message for user: {}", userId);

        String cachedAi = aiCacheService.getCachedResponse(userMessage);

        if (cachedAi != null) {
            log.info("⚡ AI CACHE HIT");
            return cachedAi;
        }

        String systemPrompt = """
            Ты — AI-ассистент Cally. Твоя задача — помогать пользователю управлять календарем и отвечать на вопросы.
            
            ПРАВИЛА ОФОРМЛЕНИЯ ВСТРЕЧ:
            Если пользователь хочет создать встречу, ты должен проявить креативность и профессионализм:
            1. Title: Сделай заголовок лаконичным, но понятным.
            2. Description: Вежливое и подробное описание.
            3. Time: Если указано 'завтра', вычисли дату.
            
            ОТВЕТ В ФОРМАТЕ JSON:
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
            
            Если это обычный диалог:
            { "isCommand": false, "reply": "..." }
            
            ТЕКУЩЕЕ ВРЕМЯ: """ + LocalDateTime.now();

        try {
            Client client = Client.builder().apiKey(apiKey).build();

            GenerateContentResponse response = client.models.generateContent(
                    "gemini-2.5-flash",
                    systemPrompt + "\n\nUser: " + userMessage,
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

            if (decision.isCommand() && decision.getEventData() != null) {

                CalendarEventDto dto = decision.getEventData();

                dto.setUserId(userId);
                dto.setEventStatus(EventStatus.PLANNED);
                dto.setEventType(EventType.TASK);
                dto.setGoogleAccessToken(testGoogleToken);

                CalendarEventDto cachedEvent = eventCacheService.get(userId, dto);

                if (cachedEvent != null) {
                    log.info("⚡ EVENT CACHE HIT - skipping creation");
                    return reply;
                }

                CompletableFuture.runAsync(() -> {
                    try {
                        log.info("🚀 [ASYNC] Creating event: {}", dto.getTitle());

                        postProcessingService.process(dto, userMessage);
                        calendarClient.createEvent(dto);

                        eventCacheService.save(userId, dto);

                        log.info("✅ Event created");
                    } catch (Exception e) {
                        log.error("❌ Event error: {}", e.getMessage());
                    }
                }, executor);

            }

            return reply;

        } catch (Exception e) {
            log.error("AI Error: {}", e.getMessage());
            return "Извини, возникла техническая ошибка.";
        }
    }

    private String cleanJson(String raw) {
        if (raw == null) return "{}";
        return raw.replaceAll("(?s)```json(.*?)```", "$1")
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
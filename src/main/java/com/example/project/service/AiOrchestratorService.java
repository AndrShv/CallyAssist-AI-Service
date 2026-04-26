package com.example.project.service;

import com.example.project.clients.CalendarClient;
import com.example.project.dto.CalendarEventDto;
import com.example.project.enums.EventStatus;
import com.example.project.enums.EventType;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.genai.Client;
import com.google.genai.types.GenerateContentResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiOrchestratorService {

    private final CalendarClient calendarClient;
    private final ObjectMapper objectMapper;


    //TODO заменять токен по его истечению
    //TODO Зайти Google OAuth2 Playground -> вставить в поиск https://www.googleapis.com/auth/calendar.events -> получить токен.

    @Value("${google.calendar.test-token}")
    private String testGoogleToken;

    @Value("${gemini.api.key}")
    private String apiKey;
    public String processRequest(String userMessage, UUID userId) {
        log.info("AI Orchestrator processing message for user: {}", userId);

        String systemPrompt = """
            Ты - AI ассистент Cally. Твоя задача - помогать пользователю.
            Если пользователь хочет создать событие/встречу, ты ДОЛЖЕН вернуть ТОЛЬКО JSON:
            {
              "isCommand": true,
              "reply": "Текст подтверждения",
              "eventData": {
                "title": "Заголовок",
                "description": "Описание",
                "startTime": "YYYY-MM-DDTHH:mm:ss",
                "endTime": "YYYY-MM-DDTHH:mm:ss"
              }
            }
            Если это просто вопрос, верни JSON:
            { "isCommand": false, "reply": "Твой ответ" }
            Текущее время: """ + LocalDateTime.now();

        try {
            Client client = Client.builder().apiKey(apiKey).build();
            GenerateContentResponse response = client.models.generateContent("gemini-2.5-flash", systemPrompt + "\n\nUser: " + userMessage, null);

            String rawOutput = response.text();
            String cleanJson = cleanJson(rawOutput);

            log.info("Attempting to parse JSON: {}", cleanJson);

            AiDecision decision = objectMapper.readValue(cleanJson, AiDecision.class);

            log.info("Decision object: isCommand={}, hasEventData={}",
                    decision.isCommand(),
                    (decision.getEventData() != null));


            if (decision != null && decision.isCommand() && decision.getEventData() != null) {
                CalendarEventDto dto = decision.getEventData();
                dto.setUserId(userId);
                dto.setEventStatus(EventStatus.PLANNED);
                dto.setEventType(EventType.TASK);

                dto.setGoogleAccessToken(testGoogleToken);
                log.info("🧪 Using manual Google Token for test");

                log.info("➡️ Calling CalendarService with dto: {}", dto);
                calendarClient.createEvent(dto);
                log.info("⬅️ CalendarService called successfully");

                return decision.getReply();
            }

            return decision != null ? decision.getReply() : "Ошибка: пустой ответ от ИИ";

        } catch (Exception e) {
            log.error("!!! CRITICAL AI ORCHESTRATOR ERROR: {}", e.getMessage(), e);
            return "Извини, я не смог обработать твой запрос. Ошибка: " + e.getClass().getSimpleName();
        }
    }

    private String cleanJson(String raw) {
        if (raw == null) return "{}";
        return raw.replaceAll("```json", "")
                .replaceAll("```", "")
                .trim();
    }

    @lombok.Data
    private static class AiDecision {
        @JsonProperty("isCommand")
        private boolean isCommand;
        private String reply;
        private CalendarEventDto eventData;
    }
}
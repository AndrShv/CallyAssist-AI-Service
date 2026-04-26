package com.example.project.service;

import com.example.project.clients.CalendarClient;
import com.example.project.dto.CalendarEventDto;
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
            GenerateContentResponse response = client.models.generateContent("gemini-2.0-flash", systemPrompt + "\n\nUser: " + userMessage, null);

            String jsonOutput = response.text();

            // 3. Парсим ответ
            AiDecision decision = objectMapper.readValue(jsonOutput, AiDecision.class);

            if (decision.isCommand() && decision.getEventData() != null) {
                // Обогащаем данными и вызываем Календарь
                CalendarEventDto dto = decision.getEventData();
                dto.setUserId(userId);

                calendarClient.createEvent(dto);
                return decision.getReply();
            }

            return decision.getReply();

        } catch (Exception e) {
            log.error("AI Error: ", e);
            return "Извини, я не смог обработать твой запрос.";
        }
    }

    // Внутренний класс для парсинга ответа Gemini
    @lombok.Data
    private static class AiDecision {
        private boolean isCommand;
        private String reply;
        private CalendarEventDto eventData;
    }
}
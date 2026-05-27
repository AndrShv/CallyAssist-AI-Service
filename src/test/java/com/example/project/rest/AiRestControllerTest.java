package com.example.project.rest;


import com.example.project.dto.AiRequest;
import com.example.project.filter.JwtFilter;
import com.example.project.service.AiOrchestratorService;
import com.example.project.util.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AiRestController.class)
@AutoConfigureMockMvc(addFilters = false)
@TestPropertySource(properties = {
        "AUTH_SERVICE_URL=http://localhost:8081",
        "CALENDAR_SERVICE_URL=http://localhost:8083"

})
class AiRestControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private JwtFilter jwtFilter;

    @MockBean
    private JwtUtil jwtUtil;


    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private AiOrchestratorService aiOrchestratorService;

    @Test
    @DisplayName("POST /api/ai/process -> Успешная обработка запроса")
    void process_Success() throws Exception {
        // Данные запроса
        UUID userId = UUID.randomUUID();
        AiRequest request = new AiRequest("Hello AI", userId);
        String expectedResponse = "AI response content";

        // Настройка мока
        when(aiOrchestratorService.processRequest(eq("Hello AI"), eq(userId)))
                .thenReturn(expectedResponse);

        // Выполнение запроса
        mockMvc.perform(post("/api/ai/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(content().string(expectedResponse));

        // Проверка, что сервис был вызван с нужными параметрами
        verify(aiOrchestratorService).processRequest("Hello AI", userId);
    }

    @Test
    @DisplayName("POST /api/ai/process -> Ошибка 400 при пустом теле")
    void process_EmptyBody_ReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/ai/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(""))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /api/ai/process -> Обработка случая, когда сервис возвращает пустую строку")
    void process_ServiceReturnsEmptyString() throws Exception {
        AiRequest request = new AiRequest("Valid message", UUID.randomUUID());
        when(aiOrchestratorService.processRequest(anyString(), any(UUID.class)))
                .thenReturn("");

        mockMvc.perform(post("/api/ai/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(content().string(""));
    }

    @Test
    @DisplayName("POST /api/ai/process -> Проверка корректного маппинга JSON на объект AiRequest")
    void process_JsonMappingCheck() throws Exception {
        String json = "{\"message\":\"test message\", \"userId\":\"550e8400-e29b-41d4-a716-446655440000\"}";

        when(aiOrchestratorService.processRequest(anyString(), any(UUID.class)))
                .thenReturn("OK");

        mockMvc.perform(post("/api/ai/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk())
                .andExpect(handler().methodName("process"));
    }
}

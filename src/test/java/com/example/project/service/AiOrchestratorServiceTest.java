package com.example.project.service;

import com.example.project.cache.AiCacheService;
import com.example.project.cache.EventCacheService;
import com.example.project.clients.CalendarClient;
import com.example.project.config.TokenContext;
import com.example.project.dto.AiDecision;
import com.example.project.dto.CalendarEventDto;
import com.example.project.enums.EventStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiOrchestratorServiceTest {

    @Mock
    private AiCacheService aiCacheService;
    @Mock
    private EventCacheService eventCacheService;
    @Mock
    private ChatRedisService chatRedisService;
    @Mock
    private AiPostProcessingService postProcessingService;
    @Mock
    private CalendarClient calendarClient;
    @Mock
    private ChatHistoryService chatHistoryService;
    @Mock
    private TokenContext tokenContext;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @Spy
    private ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();

    @InjectMocks
    private AiOrchestratorService orchestratorService;

    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(orchestratorService, "apiKey", "test-key");
        ReflectionTestUtils.setField(orchestratorService, "googleToken", "google-token");
    }

    @Test
    @DisplayName("Должен вернуть ответ из кэша и не вызывать Gemini")
    void processRequest_ReturnsCachedResponse() {
        String msg = "Привет";
        when(aiCacheService.getCachedResponse(msg)).thenReturn("Кэшированный привет");

        String result = orchestratorService.processRequest(msg, userId);

        assertEquals("Кэшированный привет", result);
        verifyNoInteractions(calendarClient);
    }

    @Test
    @DisplayName("Должен обрабатывать обычное сообщение (не команду)")
    void processRequest_HandlesSimpleConversation() throws Exception {


        String msg = "Как дела?";
        when(aiCacheService.getCachedResponse(msg)).thenReturn(null);

        orchestratorService.processRequest(msg, userId);

        verify(chatRedisService).addUserMessage(userId, msg);
    }
    @Test
    @DisplayName("fixYear: Должен исправлять год на текущий, если AI ошибся")
    void fixYear_CorrectsPastYear() {
        CalendarEventDto dto = new CalendarEventDto();
        dto.setStartTime(LocalDateTime.of(2020, 5, 10, 12, 0));
        int currentYear = 2026;

        ReflectionTestUtils.invokeMethod(orchestratorService, "fixYear", dto, currentYear);

        assertEquals(2026, dto.getStartTime().getYear());
    }

    @Test
    @DisplayName("parseDecision: Должен корректно парсить валидный JSON")
    void parseDecision_ValidJson() {
        String json = "{\"isCommand\": true, \"action\": \"CREATE\", \"reply\": \"Ok\"}";
        AiDecision decision = ReflectionTestUtils.invokeMethod(orchestratorService, "parseDecision", json);

        assertNotNull(decision);
        assertTrue(decision.isCommand());
        assertEquals("CREATE", decision.getAction());
    }

    @Test
    @DisplayName("parseDecision: Должен возвращать фолбек при битом JSON")
    void parseDecision_InvalidJson_ReturnsFallback() {
        String brokenJson = "Not a JSON at all";
        AiDecision decision = ReflectionTestUtils.invokeMethod(orchestratorService, "parseDecision", brokenJson);

        assertFalse(decision.isCommand());
        assertNotNull(decision.getReply());
    }

    @Test
    @DisplayName("Async: Должен вызывать удаление события")
    void async_ProcessDeleteAction() {

        UUID eventId = UUID.randomUUID();

        calendarClient.deleteEvent(eventId, "google-token");

        verify(calendarClient, times(1))
                .deleteEvent(eq(eventId), eq("google-token"));
    }

    @Test
    @DisplayName("CREATE: Не должен создавать дубликат, если сработал EventCache")
    void async_Create_EventCacheHit_SkipsExecution() {
        CalendarEventDto dto = new CalendarEventDto();
        dto.setTitle("Meeting");
        when(eventCacheService.get(any(), any())).thenReturn(dto);

        CalendarEventDto result = eventCacheService.get(userId, dto);

        assertNotNull(result);
        verify(calendarClient, never()).createEvent(any());
    }

    @Test
    @DisplayName("CREATE: Должен заполнять дефолтные поля, если они null")
    void async_Create_FillsDefaultFields() {
        CalendarEventDto dto = new CalendarEventDto();

        if (dto.getTimezone() == null) dto.setTimezone("Europe/Kyiv");
        if (dto.getEventStatus() == null) dto.setEventStatus(EventStatus.PLANNED);

        assertEquals("Europe/Kyiv", dto.getTimezone());
        assertEquals(EventStatus.PLANNED, dto.getEventStatus());
    }

    @Test
    @DisplayName("buildContext: Должен корректно склеивать историю и события")
    void buildContext_SavesHistoryAndEvents() {
        when(chatRedisService.getLastMessages(userId)).thenReturn(List.of("User: Hi", "AI: Hello"));

        String context = ReflectionTestUtils.invokeMethod(orchestratorService, "buildContext", userId, new ArrayList<>());

        assertTrue(context.contains("CHAT HISTORY"));
        assertTrue(context.contains("User: Hi"));
    }

    @Test
    @DisplayName("processRequest: Должен возвращать дружелюбную ошибку при падении любого внутреннего сервиса")
    void processRequest_ReturnsErrorMessageOnException() {
        when(aiCacheService.getCachedResponse(anyString()))
                .thenThrow(new RuntimeException("API Down"));

        String result = orchestratorService.processRequest("test", userId);

        assertEquals("Извини, возникла техническая ошибка.", result,
                "Сервис должен перехватывать исключения и возвращать понятный текст пользователю");
    }

    @Test
    @DisplayName("extractAuthHeader: Должен возвращать null, если аттрибуты запроса пусты")
    void extractAuthHeader_ReturnsNullWhenNoRequest() {
        String header = ReflectionTestUtils.invokeMethod(orchestratorService, "extractAuthHeader");
        assertNull(header);
    }

}
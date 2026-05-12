package com.example.project.service;


import com.example.project.dto.CalendarEventDto;
import com.example.project.enums.EventStatus;
import com.example.project.enums.EventType;
import com.example.project.exceptions.IllegalTimeSettingException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AiPostProcessingServiceTest {

    private final AiPostProcessingService service = new AiPostProcessingService();

    @Test
    @DisplayName("Должен устанавливать дефолтные значения, если поля пусты")
    void process_SetsDefaultValues() {
        CalendarEventDto dto = CalendarEventDto.builder().build();

        service.process(dto, "No emails here");

        assertEquals(EventType.TASK, dto.getEventType());
        assertEquals(EventStatus.PLANNED, dto.getEventStatus());
        assertEquals("Europe/Kyiv", dto.getTimezone());
    }

    @Test
    @DisplayName("Должен выбрасывать исключение, если старт позже конца")
    void process_ThrowsExceptionForInvalidTime() {
        CalendarEventDto dto = CalendarEventDto.builder()
                .startTime(LocalDateTime.now().plusHours(2))
                .endTime(LocalDateTime.now().plusHours(1))
                .build();

        assertThrows(IllegalTimeSettingException.class, () -> service.process(dto, "test"));
    }

    @Test
    @DisplayName("Должен извлекать email-адреса из сообщения пользователя")
    void process_ExtractsEmails() {
        CalendarEventDto dto = CalendarEventDto.builder().build();
        String message = "Пригласи test@example.com и admin@work.ua на встречу";

        service.process(dto, message);

        assertNotNull(dto.getParticipantsEmails());
        assertEquals(2, dto.getParticipantsEmails().size());
        assertTrue(dto.getParticipantsEmails().contains("test@example.com"));
        assertTrue(dto.getParticipantsEmails().contains("admin@work.ua"));
    }

    @Test
    @DisplayName("Не должен перезаписывать уже существующие имейлы")
    void process_DoesNotOverwriteExistingEmails() {
        List<String> existingEmails = new ArrayList<>(List.of("already@exists.com"));
        CalendarEventDto dto = CalendarEventDto.builder()
                .participantsEmails(existingEmails)
                .build();

        service.process(dto, "Contact new@email.com");

        assertEquals(1, dto.getParticipantsEmails().size());
        assertEquals("already@exists.com", dto.getParticipantsEmails().get(0));
    }

    @Test
    @DisplayName("Должен корректно работать, если в сообщении нет имейлов")
    void process_NoEmailsInMessage_ReturnsEmptyList() {
        CalendarEventDto dto = CalendarEventDto.builder().build();

        service.process(dto, "Просто сообщение без адресов");

        assertNotNull(dto.getParticipantsEmails());
        assertTrue(dto.getParticipantsEmails().isEmpty());
    }

    @Test
    @DisplayName("Должен разрешать создание события, если время начала равно времени конца")
    void process_SameStartAndEndTime_DoesNotThrow() {
        LocalDateTime now = LocalDateTime.now();
        CalendarEventDto dto = CalendarEventDto.builder()
                .startTime(now)
                .endTime(now)
                .build();

        assertDoesNotThrow(() -> service.process(dto, "test"));
    }

    @Test
    @DisplayName("Не должен заменять уже установленные значения (Type, Status, Timezone)")
    void process_DoesNotOverwriteDefaultFieldsIfPresent() {
        CalendarEventDto dto = CalendarEventDto.builder()
                .eventType(EventType.MEETING)
                .eventStatus(EventStatus.CONFIRMED)
                .timezone("UTC")
                .build();

        service.process(dto, "test");

        assertEquals(EventType.MEETING, dto.getEventType());
        assertEquals(EventStatus.CONFIRMED, dto.getEventStatus());
        assertEquals("UTC", dto.getTimezone());
    }
}

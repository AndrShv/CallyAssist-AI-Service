package com.example.project.service;

import com.example.project.dto.CalendarEventDto;
import com.example.project.enums.EventStatus;
import com.example.project.enums.EventType;
import com.example.project.exceptions.IllegalTimeSettingException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.ArrayList;
import java.util.List;


@Service
@Slf4j
public class AiPostProcessingService {

    public void process(CalendarEventDto dto, String userMessage) {
        log.info("🔍 Post-processing event data...");

        if (dto.getStartTime() != null && dto.getEndTime() != null &&
                dto.getStartTime().isAfter(dto.getEndTime())) {
            throw new IllegalTimeSettingException("Время начала не может быть позже времени окончания");
        }

        if (dto.getEventType() == null) dto.setEventType(EventType.TASK);
        if (dto.getEventStatus() == null) dto.setEventStatus(EventStatus.PLANNED);
        if (dto.getTimezone() == null) dto.setTimezone("Europe/Kyiv");

        if (dto.getParticipantsEmails() == null || dto.getParticipantsEmails().isEmpty()) {
            dto.setParticipantsEmails(extractEmails(userMessage));
        }

        log.info("✅ Post-processing done for: {}", dto.getTitle());
    }

    private List<String> extractEmails(String text) {
        List<String> emails = new ArrayList<>();
        Pattern pattern = Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-z]{2,}");
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            emails.add(matcher.group());
        }
        return emails;
    }
}
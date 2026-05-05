package com.example.project.dto;

import com.example.project.enums.EventStatus;
import com.example.project.enums.EventType;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CalendarEventDto {

    private UUID id;

    private String title;
    private String description;

    private LocalDateTime startTime;
    private LocalDateTime endTime;

    private Double duration;

    private EventType eventType;
    private EventStatus eventStatus;

    private String timezone;

    private UUID userId;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    private List<String> participantsEmails;
    private String googleAccessToken;

    private String googleEventId;
    private String googleMeetLink;

    private int sequence;

    private String requestId;

}
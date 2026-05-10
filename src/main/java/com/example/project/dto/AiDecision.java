package com.example.project.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class AiDecision {
    @JsonProperty("isCommand")
    private boolean isCommand;
    private String action;
    private String eventId;
    private String reply;
    private CalendarEventDto eventData;
}

package com.example.project.clients;

import com.example.project.dto.CalendarEventDto;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@FeignClient(
        name = "calendar-service",
        url = "${CALENDAR_SERVICE_URL}"
)
public interface CalendarClient {

    @PostMapping("/api/events")
    CalendarEventDto createEvent(
            @RequestHeader("Authorization") String authHeader,
            @RequestBody CalendarEventDto dto
    );

    @PutMapping("/api/events")
    CalendarEventDto updateEvent(
            @RequestHeader("Authorization") String authHeader,
            @RequestBody CalendarEventDto dto
    );

    @DeleteMapping("/api/events/{id}")
    void deleteEvent(
            @RequestHeader("Authorization") String authHeader,
            @PathVariable("id") UUID id
    );

    @GetMapping("/api/events/me")
    List<CalendarEventDto> getMyEvents(
            @RequestHeader("Authorization") String authHeader
    );
}
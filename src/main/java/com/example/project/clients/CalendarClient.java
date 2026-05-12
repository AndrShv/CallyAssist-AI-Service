package com.example.project.clients;

import com.example.project.config.FeignConfig;
import com.example.project.dto.CalendarEventDto;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@FeignClient(
        name = "calendar-service",
        url = "${CALENDAR_SERVICE_URL}",
        configuration = FeignConfig.class
)
public interface CalendarClient {

    @PostMapping("/api/events")
    CalendarEventDto createEvent(@RequestBody CalendarEventDto dto);

    @PutMapping("/api/events")
    CalendarEventDto updateEvent(@RequestBody CalendarEventDto dto);

    @DeleteMapping("/api/events/{id}")
    void deleteEvent(@PathVariable("id") UUID id);
    @DeleteMapping("/api/events/{id}")
    void deleteEvent(@PathVariable("id") UUID id,
                     @RequestHeader("X-Google-Token") String googleAccessToken);

    @GetMapping("/api/events/me")
    List<CalendarEventDto> getMyEvents();
}
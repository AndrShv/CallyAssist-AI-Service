package com.example.project.clients;

import com.example.project.config.FeignClientInterceptor;
import com.example.project.dto.CalendarEventDto;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(
        name = "calendar-service",
        url = "${CALENDAR_SERVICE_URL}",
        configuration = FeignClientInterceptor.class
)
public interface CalendarClient {

    @PostMapping("/api/events")
    CalendarEventDto createEvent(@RequestBody CalendarEventDto dto);
}

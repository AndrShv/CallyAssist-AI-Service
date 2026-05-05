package com.example.project.cache;

import com.example.project.dto.CalendarEventDto;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EventCacheService {

    private final RedisTemplate<String, Object> redisTemplate;

    private String key(UUID userId, CalendarEventDto dto) {
        return "event:" + userId + ":" +
                (dto.getTitle() + dto.getStartTime()).hashCode();
    }

    public CalendarEventDto get(UUID userId, CalendarEventDto dto) {
        return (CalendarEventDto) redisTemplate.opsForValue().get(key(userId, dto));
    }

    public void save(UUID userId, CalendarEventDto dto) {
        redisTemplate.opsForValue().set(
                key(userId, dto),
                dto,
                Duration.ofHours(1)
        );
    }
}

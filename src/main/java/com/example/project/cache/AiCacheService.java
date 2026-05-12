package com.example.project.cache;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
@RequiredArgsConstructor
public class AiCacheService {

    private final RedisTemplate<String, Object> redisTemplate;

    private String buildKey(String message) {
        return "ai:response:" + message.hashCode();
    }

    public String getCachedResponse(String message) {
        return (String) redisTemplate.opsForValue().get(buildKey(message));
    }

    public void cacheResponse(String message, String response) {
        redisTemplate.opsForValue().set(
                buildKey(message),
                response,
                Duration.ofMinutes(30)
        );
    }
}

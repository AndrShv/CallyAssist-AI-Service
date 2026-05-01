package com.example.project.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
@Service
@RequiredArgsConstructor
public class ChatRedisService {

    private final RedisTemplate<String, Object> redisTemplate;

    private String key(UUID userId) {
        return "chat:" + userId;
    }

    public void addUserMessage(UUID userId, String message) {
        redisTemplate.opsForList()
                .rightPush(key(userId), "USER: " + message);

        trim(userId);
    }

    public void addAiMessage(UUID userId, String message) {
        redisTemplate.opsForList()
                .rightPush(key(userId), "AI: " + message);

        trim(userId);
    }

    public List<Object> getLastMessages(UUID userId) {
        return redisTemplate.opsForList()
                .range(key(userId), -20, -1);
    }

    private void trim(UUID userId) {
        redisTemplate.opsForList().trim(key(userId), -20, -1);
    }
}
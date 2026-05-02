package com.example.project.entity;

import jakarta.persistence.Id;
import org.springframework.data.redis.core.RedisHash;

@RedisHash("chat_cache")
public class ChatCache {
    @Id
    private String id;
}

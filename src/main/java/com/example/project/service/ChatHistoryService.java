package com.example.project.service;

import com.example.project.entity.ChatHistory;
import com.example.project.repository.ChatHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ChatHistoryService {

    private final ChatHistoryRepository repository;

    @Async("aiTaskExecutor")
    public void save(UUID userId, String userMessage, String aiResponse) {

        ChatHistory history = ChatHistory.builder()
                .userId(userId)
                .userMessage(userMessage)
                .aiResponse(aiResponse)
                .createdAt(LocalDateTime.now())
                .build();

        repository.save(history);
    }
}

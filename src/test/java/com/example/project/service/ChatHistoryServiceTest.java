package com.example.project.service;


import com.example.project.entity.ChatHistory;
import com.example.project.repository.ChatHistoryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ChatHistoryServiceTest {

    @Mock
    private ChatHistoryRepository repository;

    @InjectMocks
    private ChatHistoryService chatHistoryService;

    @Test
    @DisplayName("Должен корректно сохранять историю чата")
    void save_ShouldSaveCorrectEntity() {
        UUID userId = UUID.randomUUID();
        String userMsg = "Hello";
        String aiResp = "Hi there";

        chatHistoryService.save(userId, userMsg, aiResp);

        ArgumentCaptor<ChatHistory> historyCaptor = ArgumentCaptor.forClass(ChatHistory.class);
        verify(repository).save(historyCaptor.capture());

        ChatHistory savedHistory = historyCaptor.getValue();
        assertEquals(userId, savedHistory.getUserId());
        assertEquals(userMsg, savedHistory.getUserMessage());
        assertEquals(aiResp, savedHistory.getAiResponse());
        assertNotNull(savedHistory.getCreatedAt());
    }

    @Test
    @DisplayName("Должен вызывать метод save репозитория ровно один раз")
    void save_CallsRepositoryExactlyOnce() {
        chatHistoryService.save(UUID.randomUUID(), "msg", "resp");

        verify(repository, org.mockito.Mockito.times(1)).save(any(ChatHistory.class));
    }

    @Test
    @DisplayName("Должен сохранять пустые строки, если они пришли на вход")
    void save_HandlesEmptyStrings() {
        UUID userId = UUID.randomUUID();

        chatHistoryService.save(userId, "", "");

        ArgumentCaptor<ChatHistory> historyCaptor = ArgumentCaptor.forClass(ChatHistory.class);
        verify(repository).save(historyCaptor.capture());

        assertEquals("", historyCaptor.getValue().getUserMessage());
        assertEquals("", historyCaptor.getValue().getAiResponse());
    }
}

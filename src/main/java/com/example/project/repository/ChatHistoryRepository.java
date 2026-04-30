package com.example.project.repository;

import com.example.project.entity.ChatHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ChatHistoryRepository extends JpaRepository<ChatHistory, UUID> {
}

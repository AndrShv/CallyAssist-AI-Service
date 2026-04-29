package com.example.project.entity;



import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Table(name = "chat_history")
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
public class ChatHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID userId;

    @Column(length = 4000)
    private String userMessage;

    @Column(length = 4000)
    private String aiResponse;

    private LocalDateTime createdAt;
}

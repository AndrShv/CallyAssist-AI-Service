package com.example.project.rest;

import com.example.project.service.AiOrchestratorService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiRestController {

    private final AiOrchestratorService aiOrchestratorService;

    @PostMapping("/process")
    public String process(@RequestParam String message, @RequestParam UUID userId) {
        return aiOrchestratorService.processRequest(message, userId);
    }
}
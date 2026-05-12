package com.example.project.rest;

import com.example.project.dto.AiRequest;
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
    public String process(@RequestBody AiRequest request) {
        return aiOrchestratorService.processRequest(request.getMessage(), request.getUserId());
    }
}
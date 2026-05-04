package com.example.project.config;

import org.springframework.stereotype.Component;

@Component
public class TokenContext {

    private final InheritableThreadLocal<String> tokenHolder = new InheritableThreadLocal<>();

    public void setToken(String token) {
        if (token != null) {
            tokenHolder.set(token);
        }
    }

    public String getToken() {
        return tokenHolder.get();
    }

    public void clear() {
        tokenHolder.remove();
    }
}
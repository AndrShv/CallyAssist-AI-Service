package com.example.project.exceptions;

public class IllegalTimeSettingException extends RuntimeException {
    public IllegalTimeSettingException(String message) {
        super(message);
    }
}

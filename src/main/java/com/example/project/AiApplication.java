package com.example.project;


import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;


@EnableFeignClients
@SpringBootApplication
public class AiApplication {
    public static void main(String[] args) {
        org.springframework.boot.SpringApplication.run(AiApplication.class, args);
    }
}

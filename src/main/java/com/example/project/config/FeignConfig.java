package com.example.project.config;

import feign.RequestInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Configuration
@RequiredArgsConstructor
public class FeignConfig {

    private final TokenContext tokenContext; 

    @Bean
    public RequestInterceptor requestInterceptor() {
        return template -> {
            String manualToken = tokenContext.getToken();
            if (manualToken != null) {
                log.debug("FeignInterceptor: using token from TokenContext");
                template.header("Authorization", manualToken);
                return;
            }

            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getCredentials() != null) {
                String token = auth.getCredentials().toString();
                if (!token.startsWith("Bearer ")) {
                    token = "Bearer " + token;
                }
                template.header("Authorization", token);
                return;
            }

            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                String authHeader = attrs.getRequest().getHeader("Authorization");
                if (authHeader != null) {
                    template.header("Authorization", authHeader);
                }
            }
        };
    }

    @Bean
    public feign.Retryer feignRetryer() {
        return feign.Retryer.NEVER_RETRY;
    }

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(FeignConfig.class);
}
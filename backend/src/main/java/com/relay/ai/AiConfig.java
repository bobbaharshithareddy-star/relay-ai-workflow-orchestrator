package com.relay.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.relay.config.RelayProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;

@Configuration
public class AiConfig {

    private static final Logger log = LoggerFactory.getLogger(AiConfig.class);

    @Bean
    public AiProvider aiProvider(RelayProperties props, HttpClient httpClient, ObjectMapper mapper) {
        RelayProperties.Ai ai = props.ai();
        if ("openai".equalsIgnoreCase(ai.provider())) {
            log.info("AI provider: OpenAI-compatible endpoint {} (model {})", ai.baseUrl(), ai.model());
            return new OpenAiCompatibleProvider(httpClient, mapper, ai);
        }
        log.info("AI provider: deterministic mock (set RELAY_AI_PROVIDER=openai to use a real model)");
        return new MockAiProvider(mapper);
    }
}

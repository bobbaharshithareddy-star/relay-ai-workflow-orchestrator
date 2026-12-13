package com.relay.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Strongly-typed view of the {@code relay.*} configuration block in application.yml. */
@ConfigurationProperties(prefix = "relay")
public record RelayProperties(
        String apiToken,
        String mockWorldUrl,
        Http http,
        Worker worker,
        Retry retry,
        Ai ai) {

    public record Http(int connectTimeoutMs, int readTimeoutMs) {}

    public record Worker(boolean enabled, long pollIntervalMs, int threads, int leaseSeconds, boolean reclaimOnStartup) {}

    public record Retry(int maxAttempts, long baseBackoffMs) {}

    public record Ai(String provider, String baseUrl, String apiKey, String model, int timeoutMs,
                     boolean jsonMode, boolean redactEmailsInOutput) {}

    public String mockWorldBase() {
        return mockWorldUrl.endsWith("/") ? mockWorldUrl.substring(0, mockWorldUrl.length() - 1) : mockWorldUrl;
    }
}

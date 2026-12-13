package com.relay;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Relay - AI workflow orchestrator.
 *
 * <p>The HTTP API only validates, persists and enqueues. All workflow execution happens on the
 * background worker ({@link com.relay.engine.WorkerLoop}), which claims runs from the database-backed
 * queue and drives them through {@link com.relay.engine.RunEngine}.
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class RelayApplication {
    public static void main(String[] args) {
        SpringApplication.run(RelayApplication.class, args);
    }
}

package com.relay.workflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.relay.common.Json;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;

/** Loads data/seed_workflows.json at startup as Published (version 1). Existing workflows are left untouched. */
@Component
public class SeedLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SeedLoader.class);

    private final WorkflowRepository repo;
    private final DefinitionValidator validator;
    private final ObjectMapper mapper;
    private final Clock clock;

    public SeedLoader(WorkflowRepository repo, DefinitionValidator validator, ObjectMapper mapper, Clock clock) {
        this.repo = repo;
        this.validator = validator;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws Exception {
        JsonNode root;
        try (InputStream in = new ClassPathResource("data/seed_workflows.json").getInputStream()) {
            root = mapper.readTree(in);
        }
        int loaded = 0;
        for (JsonNode def : root.path("workflows")) {
            String id = def.path("id").asText();
            if (repo.existsById(id)) continue;
            ValidationResult r = validator.validateForPublish(def);
            if (!r.valid()) {
                log.error("Seed workflow {} is invalid and was skipped: {}", id, r.errors());
                continue;
            }
            Instant now = clock.instant();
            WorkflowEntity wf = new WorkflowEntity();
            wf.setId(id);
            wf.setName(def.path("name").asText(id));
            wf.setDescription(def.path("description").asText(""));
            wf.setStatus("published");
            wf.setDraftDefinition(Json.write(def));
            wf.setPublishedDefinition(Json.write(def));
            wf.setPublishedVersion(1);
            wf.setCreatedAt(now);
            wf.setUpdatedAt(now);
            wf.setPublishedAt(now);
            repo.save(wf);
            loaded++;
        }
        log.info("Seed workflows: {} loaded, {} total", loaded, repo.count());
    }
}

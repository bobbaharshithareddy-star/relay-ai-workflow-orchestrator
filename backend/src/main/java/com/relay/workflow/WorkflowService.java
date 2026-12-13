package com.relay.workflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.relay.common.ApiException;
import com.relay.common.Json;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class WorkflowService {

    private final WorkflowRepository repo;
    private final DefinitionValidator validator;
    private final Clock clock;

    public WorkflowService(WorkflowRepository repo, DefinitionValidator validator, Clock clock) {
        this.repo = repo;
        this.validator = validator;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<WorkflowEntity> list() {
        return repo.findAllByOrderByCreatedAtAsc();
    }

    @Transactional(readOnly = true)
    public WorkflowEntity get(String id) {
        return repo.findById(id).orElseThrow(() -> ApiException.notFound("Workflow", id));
    }

    @Transactional
    public WorkflowEntity create(JsonNode definition) {
        requireValid(validator.validateShape(definition));
        String id = definition.get("id").asText();
        if (repo.existsById(id)) {
            throw ApiException.conflict("workflow_exists", "Workflow '" + id + "' already exists; use PUT /workflows/" + id + " to edit it");
        }
        Instant now = clock.instant();
        WorkflowEntity wf = new WorkflowEntity();
        wf.setId(id);
        wf.setStatus("draft");
        wf.setCreatedAt(now);
        applyDraft(wf, definition, now);
        return repo.save(wf);
    }

    /** Edits the draft copy. A published workflow stays runnable on its frozen published definition. */
    @Transactional
    public WorkflowEntity update(String id, JsonNode definition) {
        WorkflowEntity wf = get(id);
        requireValid(validator.validateShape(definition));
        if (!id.equals(definition.get("id").asText())) {
            throw ApiException.badRequest("id_mismatch", "Definition id '" + definition.get("id").asText() + "' does not match path id '" + id + "'");
        }
        definition = preserveRedactedSecret(wf, definition);
        applyDraft(wf, definition, clock.instant());
        wf.setHasUnpublishedChanges(wf.isPublished());
        return repo.save(wf);
    }

    @Transactional
    public Map.Entry<WorkflowEntity, ValidationResult> publish(String id) {
        WorkflowEntity wf = get(id);
        JsonNode def = Json.parse(wf.getDraftDefinition());
        ValidationResult result = validator.validateForPublish(def);
        requireValid(result);
        Instant now = clock.instant();
        wf.setPublishedDefinition(wf.getDraftDefinition());
        wf.setPublishedVersion(wf.getPublishedVersion() + 1);
        wf.setStatus("published");
        wf.setHasUnpublishedChanges(false);
        wf.setPublishedAt(now);
        wf.setUpdatedAt(now);
        return Map.entry(repo.save(wf), result);
    }

    /** The API never returns real secrets; if a client sends the mask back, keep the stored secret. */
    private static JsonNode preserveRedactedSecret(WorkflowEntity wf, JsonNode definition) {
        if (!"********".equals(definition.path("trigger").path("secret").asText(null))) return definition;
        String existing = Json.parse(wf.getDraftDefinition()).path("trigger").path("secret").asText(null);
        JsonNode copy = definition.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) copy.get("trigger")).put("secret", existing);
        return copy;
    }

    private void applyDraft(WorkflowEntity wf, JsonNode definition, Instant now) {
        WorkflowDefinition d = new WorkflowDefinition(definition);
        wf.setName(d.name().isBlank() ? d.id() : d.name());
        wf.setDescription(truncate(d.description(), 2000));
        wf.setDraftDefinition(Json.write(definition));
        wf.setUpdatedAt(now);
    }

    private static void requireValid(ValidationResult r) {
        if (!r.valid()) {
            ValidationResult.Issue first = r.errors().get(0);
            String msg = r.errors().size() == 1 ? first.message()
                    : first.message() + " (and " + (r.errors().size() - 1) + " more error(s))";
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, first.code(), msg,
                    Map.of("errors", r.errors(), "warnings", r.warnings()));
        }
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}

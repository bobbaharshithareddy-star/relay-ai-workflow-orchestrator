package com.relay.workflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.relay.common.Json;
import com.relay.run.RunEntity;
import com.relay.run.RunService;
import com.relay.run.RunView;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/workflows")
public class WorkflowController {

    private final WorkflowService workflows;
    private final RunService runs;

    public WorkflowController(WorkflowService workflows, RunService runs) {
        this.workflows = workflows;
        this.runs = runs;
    }

    @GetMapping
    public List<Map<String, Object>> list() {
        return workflows.list().stream().map(w -> summary(w)).toList();
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable String id) {
        return detail(workflows.get(id));
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestBody JsonNode definition) {
        return ResponseEntity.status(HttpStatus.CREATED).body(detail(workflows.create(definition)));
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable String id, @RequestBody JsonNode definition) {
        return detail(workflows.update(id, definition));
    }

    @PostMapping("/{id}/publish")
    public Map<String, Object> publish(@PathVariable String id) {
        var result = workflows.publish(id);
        Map<String, Object> body = detail(result.getKey());
        body.put("warnings", result.getValue().warnings());
        return body;
    }

    /** Manual trigger: body {@code {"input": {...}}}; the input becomes {{trigger.body}}. */
    @PostMapping("/{id}/trigger")
    public ResponseEntity<Map<String, Object>> trigger(@PathVariable String id,
                                                       @RequestBody(required = false) JsonNode body) {
        JsonNode input = body == null ? Json.object() : body.path("input");
        if (input.isMissingNode() || input.isNull()) input = Json.object();
        RunEntity run = runs.trigger(id, "manual", input);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(RunView.accepted(run));
    }

    static Map<String, Object> summary(WorkflowEntity w) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", w.getId());
        m.put("name", w.getName());
        m.put("description", w.getDescription());
        m.put("status", w.getStatus());
        m.put("published_version", w.getPublishedVersion());
        m.put("has_unpublished_changes", w.isHasUnpublishedChanges());
        WorkflowDefinition d = new WorkflowDefinition(Json.parse(
                w.isPublished() ? w.getPublishedDefinition() : w.getDraftDefinition()));
        m.put("trigger_type", d.triggerType());
        m.put("node_count", d.nodes().size());
        m.put("created_at", w.getCreatedAt());
        m.put("updated_at", w.getUpdatedAt());
        m.put("published_at", w.getPublishedAt());
        return m;
    }

    static Map<String, Object> detail(WorkflowEntity w) {
        Map<String, Object> m = summary(w);
        m.put("definition", SecretRedactor.redact(Json.parse(w.getDraftDefinition())));
        m.put("published_definition", w.isPublished() ? SecretRedactor.redact(Json.parse(w.getPublishedDefinition())) : null);
        return m;
    }
}

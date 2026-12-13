package com.relay.approval;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/approvals")
public class ApprovalController {

    /** Single demo token covers all personas, so the decider is a constant (the field still exists). */
    static final String DEMO_APPROVER = "demo-approver";

    private final ApprovalService approvals;

    public ApprovalController(ApprovalService approvals) {
        this.approvals = approvals;
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) String status) {
        return approvals.list(status).stream().map(ApprovalController::view).toList();
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable String id) {
        return view(approvals.get(id));
    }

    @PostMapping("/{id}/approve")
    public Map<String, Object> approve(@PathVariable String id, @RequestBody(required = false) JsonNode body) {
        return view(approvals.approve(id, decider(body), comment(body)));
    }

    @PostMapping("/{id}/reject")
    public Map<String, Object> reject(@PathVariable String id, @RequestBody(required = false) JsonNode body) {
        return view(approvals.reject(id, decider(body), comment(body)));
    }

    private static String decider(JsonNode body) {
        String by = body == null ? null : body.path("decided_by").asText(null);
        return by == null || by.isBlank() ? DEMO_APPROVER : by.substring(0, Math.min(by.length(), 100));
    }

    private static String comment(JsonNode body) {
        String c = body == null ? null : body.path("comment").asText(null);
        return c == null ? null : c.substring(0, Math.min(c.length(), 1000));
    }

    static Map<String, Object> view(ApprovalEntity a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId());
        m.put("run_id", a.getRunId());
        m.put("workflow_id", a.getWorkflowId());
        m.put("node_id", a.getNodeId());
        m.put("message", a.getMessage());
        m.put("status", a.getStatus().api());
        m.put("decided_by", a.getDecidedBy());
        m.put("decided_at", a.getDecidedAt());
        m.put("comment", a.getComment());
        m.put("created_at", a.getCreatedAt());
        return m;
    }
}

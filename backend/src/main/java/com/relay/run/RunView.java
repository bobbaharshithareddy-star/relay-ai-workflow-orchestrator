package com.relay.run;

import com.relay.common.Json;
import com.relay.workflow.SecretRedactor;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON views of runs and their step traces. */
public final class RunView {
    private RunView() {}

    public static Map<String, Object> accepted(RunEntity run) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("run_id", run.getId());
        m.put("id", run.getId());
        m.put("workflow_id", run.getWorkflowId());
        m.put("status", run.getStatus().api());
        return m;
    }

    public static Map<String, Object> summary(RunEntity r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("run_id", r.getId());
        m.put("id", r.getId());
        m.put("workflow_id", r.getWorkflowId());
        m.put("workflow_version", r.getWorkflowVersion());
        m.put("status", r.getStatus().api());
        m.put("trigger_type", r.getTriggerType());
        m.put("current_node_id", r.getCurrentNodeId());
        m.put("steps_executed", r.getStepsExecuted());
        m.put("max_steps", r.getMaxSteps());
        m.put("ai_tokens_used", r.getAiTokensUsed());
        m.put("cancel_requested", r.isCancelRequested());
        if (r.getError() != null) {
            m.put("error", Map.of("message", r.getError(), "code", r.getErrorCode() == null ? "error" : r.getErrorCode()));
        } else {
            m.put("error", null);
        }
        m.put("created_at", r.getCreatedAt());
        m.put("started_at", r.getStartedAt());
        m.put("finished_at", r.getFinishedAt());
        m.put("duration_ms", r.getStartedAt() != null && r.getFinishedAt() != null
                ? Duration.between(r.getStartedAt(), r.getFinishedAt()).toMillis() : null);
        return m;
    }

    public static Map<String, Object> detail(RunEntity r, List<StepEntity> steps) {
        Map<String, Object> m = summary(r);
        m.put("input", Json.parse(r.getInput()));
        m.put("definition_snapshot", SecretRedactor.redact(Json.parse(r.getDefinitionSnapshot())));
        m.put("steps", steps.stream().map(RunView::step).toList());
        return m;
    }

    public static Map<String, Object> step(StepEntity s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sequence", s.getSequence());
        m.put("node_id", s.getNodeId());
        m.put("type", s.getNodeType());
        m.put("status", s.getStatus().api());
        m.put("attempt", s.getAttempt());
        m.put("input", Json.parse(s.getResolvedInput()));
        m.put("output", Json.parse(s.getOutput()));
        m.put("error", s.getError());
        m.put("detail", Json.parse(s.getDetail()));
        if (s.getTokensPrompt() != null || s.getTokensCompletion() != null) {
            int p = s.getTokensPrompt() == null ? 0 : s.getTokensPrompt();
            int c = s.getTokensCompletion() == null ? 0 : s.getTokensCompletion();
            m.put("tokens", Map.of("prompt", p, "completion", c, "total", p + c));
        } else {
            m.put("tokens", null);
        }
        m.put("idempotency_key", s.getIdempotencyKey());
        m.put("approval_id", s.getApprovalId());
        m.put("resume_at", s.getResumeAt());
        m.put("started_at", s.getStartedAt());
        m.put("finished_at", s.getFinishedAt());
        m.put("duration_ms", s.getDurationMs());
        return m;
    }
}

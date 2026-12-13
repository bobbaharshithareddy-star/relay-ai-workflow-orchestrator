package com.relay.run;

import com.fasterxml.jackson.databind.JsonNode;
import com.relay.approval.ApprovalRepository;
import com.relay.common.ApiException;
import com.relay.common.Ids;
import com.relay.common.Json;
import com.relay.workflow.WorkflowDefinition;
import com.relay.workflow.WorkflowEntity;
import com.relay.workflow.WorkflowService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

/** API-side run operations: trigger (enqueue), read, list, cancel. Never executes nodes. */
@Service
public class RunService {

    private static final Logger log = LoggerFactory.getLogger(RunService.class);

    private final RunRepository runs;
    private final StepRepository steps;
    private final ApprovalRepository approvals;
    private final WorkflowService workflows;
    private final Clock clock;

    public RunService(RunRepository runs, StepRepository steps, ApprovalRepository approvals,
                      WorkflowService workflows, Clock clock) {
        this.runs = runs;
        this.steps = steps;
        this.approvals = approvals;
        this.workflows = workflows;
        this.clock = clock;
    }

    /**
     * Enqueue a run: snapshot the published definition and insert a queued run row.
     * Returns immediately - the worker loop picks it up.
     */
    @Transactional
    public RunEntity trigger(String workflowId, String triggerType, JsonNode input) {
        WorkflowEntity wf = workflows.get(workflowId);
        if (!wf.isPublished()) {
            throw ApiException.conflict("workflow_not_published",
                    "Workflow '" + workflowId + "' is a draft; publish it before triggering runs");
        }
        WorkflowDefinition def = new WorkflowDefinition(Json.parse(wf.getPublishedDefinition()));
        Instant now = clock.instant();
        RunEntity run = new RunEntity();
        run.setId(Ids.newId("run"));
        run.setWorkflowId(workflowId);
        run.setWorkflowVersion(wf.getPublishedVersion());
        run.setDefinitionSnapshot(wf.getPublishedDefinition());
        run.setStatus(RunStatus.QUEUED);
        run.setTriggerType(triggerType);
        run.setInput(Json.write(input));
        run.setCurrentNodeId(def.entry());
        run.setMaxSteps(def.maxSteps());
        run.setAvailableAt(now);
        run.setCreatedAt(now);
        runs.save(run);
        log.info("Enqueued {} for {} (v{}) via {}", run.getId(), workflowId, wf.getPublishedVersion(), triggerType);
        return run;
    }

    /** Webhook trigger: the workflow's secret must be presented in X-Relay-Secret. */
    @Transactional
    public RunEntity triggerWebhook(String workflowId, String presentedSecret, JsonNode body) {
        WorkflowEntity wf = workflows.get(workflowId);
        if (!wf.isPublished()) {
            throw ApiException.conflict("workflow_not_published", "Workflow '" + workflowId + "' is not published");
        }
        WorkflowDefinition def = new WorkflowDefinition(Json.parse(wf.getPublishedDefinition()));
        if (!"webhook".equals(def.triggerType())) {
            throw ApiException.badRequest("webhook_not_enabled",
                    "Workflow '" + workflowId + "' does not have a webhook trigger (trigger type is '" + def.triggerType() + "')");
        }
        String expected = def.webhookSecret();
        if (presentedSecret == null || expected == null || !MessageDigest.isEqual(
                presentedSecret.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "invalid_webhook_secret",
                    "Missing or incorrect X-Relay-Secret for workflow '" + workflowId + "'");
        }
        return trigger(workflowId, "webhook", body);
    }

    @Transactional(readOnly = true)
    public RunEntity get(String runId) {
        return runs.findById(runId).orElseThrow(() -> ApiException.notFound("Run", runId));
    }

    @Transactional(readOnly = true)
    public List<StepEntity> steps(String runId) {
        return steps.findByRunIdOrderBySequenceAsc(runId);
    }

    @Transactional(readOnly = true)
    public List<RunEntity> list(String workflowId, String status, int limit) {
        var page = PageRequest.of(0, Math.max(1, Math.min(limit, 500)));
        RunStatus st = null;
        if (status != null && !status.isBlank()) {
            try {
                st = RunStatus.fromApi(status);
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("invalid_status", "Unknown run status '" + status + "'");
            }
        }
        boolean hasWf = workflowId != null && !workflowId.isBlank();
        if (hasWf && st != null) return runs.findByWorkflowIdAndStatusOrderByCreatedAtDesc(workflowId, st, page);
        if (hasWf) return runs.findByWorkflowIdOrderByCreatedAtDesc(workflowId, page);
        if (st != null) return runs.findByStatusOrderByCreatedAtDesc(st, page);
        return runs.findAllByOrderByCreatedAtDesc(page);
    }

    /**
     * Cancel semantics:
     * queued -> cancelled immediately (nothing executed); waiting_approval -> cancelled and its approval
     * closed; running -> cooperative (the worker stops between steps); terminal -> 409.
     */
    @Transactional
    public RunEntity cancel(String runId, String by) {
        RunEntity run = get(runId);
        Instant now = clock.instant();
        String reason = "Cancelled by " + by;
        switch (run.getStatus()) {
            case SUCCEEDED, FAILED, CANCELLED -> throw ApiException.conflict("run_terminal",
                    "Run '" + runId + "' is already " + run.getStatus().api() + " and cannot be cancelled");
            case WAITING_APPROVAL -> {
                if (runs.leaveWaitingApproval(runId, RunStatus.CANCELLED, now, now, reason, "cancelled") == 1) {
                    approvals.closePendingForRun(runId, by, now);
                    markWaitingStepsCancelled(runId, now);
                    return get(runId);
                }
                return cancel(runId, by); // state changed underneath us; re-evaluate
            }
            case QUEUED -> {
                if (runs.cancelIfUnclaimed(runId, now, reason) == 1) return get(runId);
                runs.requestCancel(runId, now);
            }
            case RUNNING -> runs.requestCancel(runId, now);
        }
        return get(runId);
    }

    void markWaitingStepsCancelled(String runId, Instant now) {
        for (StepEntity s : steps.findByRunIdAndStatus(runId, StepStatus.WAITING)) {
            s.setStatus(StepStatus.CANCELLED);
            s.setFinishedAt(now);
            if (s.getStartedAt() != null) s.setDurationMs(now.toEpochMilli() - s.getStartedAt().toEpochMilli());
            steps.save(s);
        }
    }
}

package com.relay.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.relay.approval.ApprovalEntity;
import com.relay.approval.ApprovalRepository;
import com.relay.approval.ApprovalStatus;
import com.relay.common.Ids;
import com.relay.common.Json;
import com.relay.run.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * All engine persistence, one short transaction per state change. The invariant that makes recovery work:
 * a step's completion (output) and the run's cursor advance are committed in the SAME transaction,
 * before the engine moves on. Resume logic derives entirely from these rows.
 */
@Component
public class RunStore {

    private final RunRepository runs;
    private final StepRepository steps;
    private final ApprovalRepository approvals;
    private final Clock clock;

    public RunStore(RunRepository runs, StepRepository steps, ApprovalRepository approvals, Clock clock) {
        this.runs = runs;
        this.steps = steps;
        this.approvals = approvals;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public RunEntity load(String runId) {
        return runs.findById(runId).orElseThrow(() -> new IllegalStateException("Run vanished: " + runId));
    }

    @Transactional
    public void markRunning(String runId) {
        RunEntity r = load(runId);
        if (r.getStatus() == RunStatus.QUEUED) r.transitionTo(RunStatus.RUNNING);
        if (r.getStartedAt() == null) r.setStartedAt(clock.instant());
        runs.save(r);
    }

    @Transactional(readOnly = true)
    public Optional<StepEntity> findStep(String runId, int sequence) {
        return steps.findByRunIdAndSequence(runId, sequence);
    }

    @Transactional
    public StepEntity createStep(String runId, String nodeId, String nodeType, int sequence, String idempotencyKey) {
        StepEntity s = new StepEntity();
        s.setRunId(runId);
        s.setNodeId(nodeId);
        s.setNodeType(nodeType);
        s.setSequence(sequence);
        s.setStatus(StepStatus.RUNNING);
        s.setAttempt(0);
        s.setIdempotencyKey(idempotencyKey);
        return steps.save(s);
    }

    /** Persist "attempt N started" BEFORE calling the outside world, so a crash is visible in the trace. */
    @Transactional
    public StepEntity beginAttempt(long stepId, JsonNode resolvedInput) {
        StepEntity s = steps.findById(stepId).orElseThrow();
        s.setAttempt(s.getAttempt() + 1);
        s.setStatus(StepStatus.RUNNING);
        if (s.getStartedAt() == null) s.setStartedAt(clock.instant());
        if (resolvedInput != null) s.setResolvedInput(Json.write(resolvedInput));
        return steps.save(s);
    }

    /** Step succeeded: persist output AND advance the run cursor atomically. */
    @Transactional
    public void completeStep(String runId, long stepId, JsonNode output, JsonNode detail,
                             Integer tokensPrompt, Integer tokensCompletion, String nextNodeId) {
        Instant now = clock.instant();
        StepEntity s = steps.findById(stepId).orElseThrow();
        s.setStatus(StepStatus.SUCCEEDED);
        s.setOutput(Json.write(output == null ? Json.object() : output));
        if (detail != null) s.setDetail(Json.write(mergeDetail(s.getDetail(), detail)));
        s.setError(null);
        s.setTokensPrompt(tokensPrompt);
        s.setTokensCompletion(tokensCompletion);
        s.setFinishedAt(now);
        if (s.getStartedAt() != null) s.setDurationMs(now.toEpochMilli() - s.getStartedAt().toEpochMilli());
        steps.save(s);

        RunEntity r = load(runId);
        r.setCurrentNodeId(nextNodeId);
        r.setStepsExecuted(s.getSequence());
        int tokens = (tokensPrompt == null ? 0 : tokensPrompt) + (tokensCompletion == null ? 0 : tokensCompletion);
        r.setAiTokensUsed(r.getAiTokensUsed() + tokens);
        r.setAvailableAt(now);
        runs.save(r);
    }

    /** Durable timer: the run is released and becomes claimable again at resumeAt. */
    @Transactional
    public void suspendForDelay(String runId, long stepId, Instant resumeAt) {
        StepEntity s = steps.findById(stepId).orElseThrow();
        s.setStatus(StepStatus.WAITING);
        s.setResumeAt(resumeAt);
        steps.save(s);
        RunEntity r = load(runId);
        r.setAvailableAt(resumeAt);
        release(r);
        runs.save(r);
    }

    /** Create the approval record and park the run in waiting_approval (not claimable by workers). */
    @Transactional
    public ApprovalEntity awaitApproval(String runId, long stepId, String message) {
        StepEntity s = steps.findById(stepId).orElseThrow();
        RunEntity r = load(runId);
        ApprovalEntity a = new ApprovalEntity();
        a.setId(Ids.newId("apr"));
        a.setRunId(runId);
        a.setWorkflowId(r.getWorkflowId());
        a.setNodeId(s.getNodeId());
        a.setStepSequence(s.getSequence());
        a.setMessage(message);
        a.setStatus(ApprovalStatus.PENDING);
        a.setCreatedAt(clock.instant());
        approvals.save(a);

        s.setStatus(StepStatus.WAITING);
        s.setApprovalId(a.getId());
        s.setOutput(Json.write(Json.object().put("approval_id", a.getId()).put("message", message)));
        steps.save(s);

        r.transitionTo(RunStatus.WAITING_APPROVAL);
        release(r);
        runs.save(r);
        return a;
    }

    @Transactional
    public void scheduleRetry(String runId, long stepId, String error, JsonNode detail, Instant retryAt) {
        StepEntity s = steps.findById(stepId).orElseThrow();
        s.setStatus(StepStatus.RETRYING);
        s.setError(error);
        if (detail != null) s.setDetail(Json.write(detail));
        steps.save(s);
        RunEntity r = load(runId);
        r.setAvailableAt(retryAt);
        release(r);
        runs.save(r);
    }

    @Transactional
    public void failRun(String runId, Long stepId, String message, String code, JsonNode detail,
                        Integer tokensPrompt, Integer tokensCompletion) {
        Instant now = clock.instant();
        int tokens = 0;
        if (stepId != null) {
            StepEntity s = steps.findById(stepId).orElseThrow();
            s.setStatus(StepStatus.FAILED);
            s.setError(message);
            if (detail != null) s.setDetail(Json.write(detail));
            if (tokensPrompt != null) s.setTokensPrompt(tokensPrompt);
            if (tokensCompletion != null) s.setTokensCompletion(tokensCompletion);
            s.setFinishedAt(now);
            if (s.getStartedAt() != null) s.setDurationMs(now.toEpochMilli() - s.getStartedAt().toEpochMilli());
            steps.save(s);
            tokens = (tokensPrompt == null ? 0 : tokensPrompt) + (tokensCompletion == null ? 0 : tokensCompletion);
        }
        RunEntity r = load(runId);
        r.transitionTo(RunStatus.FAILED);
        r.setError(message);
        r.setErrorCode(code);
        r.setAiTokensUsed(r.getAiTokensUsed() + tokens);
        r.setFinishedAt(now);
        release(r);
        runs.save(r);
    }

    @Transactional
    public void succeedRun(String runId) {
        RunEntity r = load(runId);
        r.transitionTo(RunStatus.SUCCEEDED);
        r.setCurrentNodeId(null);
        r.setFinishedAt(clock.instant());
        release(r);
        runs.save(r);
    }

    @Transactional
    public void cancelRun(String runId, String reason) {
        Instant now = clock.instant();
        RunEntity r = load(runId);
        if (r.isTerminal()) return;
        r.transitionTo(RunStatus.CANCELLED);
        r.setError(reason);
        r.setErrorCode("cancelled");
        r.setFinishedAt(now);
        release(r);
        runs.save(r);
        for (StepEntity s : steps.findByRunIdAndStatus(runId, StepStatus.WAITING)) {
            s.setStatus(StepStatus.CANCELLED);
            s.setFinishedAt(now);
            steps.save(s);
        }
        for (StepEntity s : steps.findByRunIdAndStatus(runId, StepStatus.RETRYING)) {
            s.setStatus(StepStatus.CANCELLED);
            s.setFinishedAt(now);
            steps.save(s);
        }
        approvals.closePendingForRun(runId, "operator", now);
    }

    /** Put a waiting_approval run back to sleep (defensive: approval still pending when claimed). */
    @Transactional
    public void parkWaitingApproval(String runId) {
        RunEntity r = load(runId);
        if (r.getStatus() == RunStatus.RUNNING) r.transitionTo(RunStatus.WAITING_APPROVAL);
        release(r);
        runs.save(r);
    }

    @Transactional
    public void releaseLease(String runId, Instant availableAt) {
        RunEntity r = load(runId);
        release(r);
        if (availableAt != null) r.setAvailableAt(availableAt);
        runs.save(r);
    }

    @Transactional
    public boolean renewLease(String runId, String owner, Instant until) {
        return runs.renewLease(runId, owner, until) == 1;
    }

    @Transactional(readOnly = true)
    public boolean hasApprovedApproval(String runId) {
        return approvals.existsByRunIdAndStatus(runId, ApprovalStatus.APPROVED);
    }

    @Transactional(readOnly = true)
    public Optional<ApprovalEntity> approval(String approvalId) {
        return approvalId == null ? Optional.empty() : approvals.findById(approvalId);
    }

    private static void release(RunEntity r) {
        r.setLeaseOwner(null);
        r.setLeaseUntil(null);
    }

    private static JsonNode mergeDetail(String existing, JsonNode extra) {
        JsonNode base = Json.parse(existing);
        if (!base.isObject() || !extra.isObject()) return extra;
        var merged = ((com.fasterxml.jackson.databind.node.ObjectNode) base.deepCopy());
        merged.setAll((com.fasterxml.jackson.databind.node.ObjectNode) extra);
        return merged;
    }
}

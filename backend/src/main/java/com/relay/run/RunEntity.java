package com.relay.run;

import jakarta.persistence.*;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;

/**
 * A run of a workflow. The runs table doubles as the durable queue: a run is "available" to a worker
 * when it is queued/running, {@code availableAt <= now} and it holds no live lease.
 * {@code currentNodeId} + {@code stepsExecuted} form the persisted cursor that resume logic derives from.
 */
@Entity
@DynamicUpdate // only changed columns are written, so concurrent flag updates (cancel) are never clobbered
@Table(name = "runs", indexes = {
        @Index(name = "idx_runs_queue", columnList = "status,available_at"),
        @Index(name = "idx_runs_workflow", columnList = "workflow_id,created_at")
})
public class RunEntity {

    @Id
    @Column(length = 40)
    private String id;

    @Column(name = "workflow_id", nullable = false, length = 100)
    private String workflowId;

    @Column(name = "workflow_version", nullable = false)
    private int workflowVersion;

    /** Frozen copy of the published definition at trigger time. The engine only ever executes this. */
    @Column(name = "definition_snapshot", nullable = false, length = 1_000_000)
    private String definitionSnapshot;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RunStatus status;

    @Column(name = "trigger_type", nullable = false, length = 20)
    private String triggerType;

    @Column(name = "input_json", nullable = false, length = 1_000_000)
    private String input;

    @Column(name = "current_node_id", length = 100)
    private String currentNodeId;

    @Column(name = "steps_executed", nullable = false)
    private int stepsExecuted;

    @Column(name = "max_steps", nullable = false)
    private int maxSteps;

    @Column(name = "ai_tokens_used", nullable = false)
    private long aiTokensUsed;

    @Column(name = "error_message", length = 4000)
    private String error;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "cancel_requested", nullable = false)
    private boolean cancelRequested;

    // --- queue / lease columns ---
    @Column(name = "available_at", nullable = false)
    private Instant availableAt;

    @Column(name = "lease_owner", length = 80)
    private String leaseOwner;

    @Column(name = "lease_until")
    private Instant leaseUntil;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Version
    @Column(name = "row_version")
    private Long version; // null until first insert, so Spring Data treats new runs as new (persist, not merge)

    public boolean isTerminal() { return status.isTerminal(); }

    public void transitionTo(RunStatus next) {
        if (status != null && !status.canTransitionTo(next)) {
            throw new IllegalStateException("Illegal run transition " + status + " -> " + next + " for " + id);
        }
        this.status = next;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getWorkflowId() { return workflowId; }
    public void setWorkflowId(String workflowId) { this.workflowId = workflowId; }
    public int getWorkflowVersion() { return workflowVersion; }
    public void setWorkflowVersion(int workflowVersion) { this.workflowVersion = workflowVersion; }
    public String getDefinitionSnapshot() { return definitionSnapshot; }
    public void setDefinitionSnapshot(String definitionSnapshot) { this.definitionSnapshot = definitionSnapshot; }
    public RunStatus getStatus() { return status; }
    public void setStatus(RunStatus status) { this.status = status; }
    public String getTriggerType() { return triggerType; }
    public void setTriggerType(String triggerType) { this.triggerType = triggerType; }
    public String getInput() { return input; }
    public void setInput(String input) { this.input = input; }
    public String getCurrentNodeId() { return currentNodeId; }
    public void setCurrentNodeId(String currentNodeId) { this.currentNodeId = currentNodeId; }
    public int getStepsExecuted() { return stepsExecuted; }
    public void setStepsExecuted(int stepsExecuted) { this.stepsExecuted = stepsExecuted; }
    public int getMaxSteps() { return maxSteps; }
    public void setMaxSteps(int maxSteps) { this.maxSteps = maxSteps; }
    public long getAiTokensUsed() { return aiTokensUsed; }
    public void setAiTokensUsed(long aiTokensUsed) { this.aiTokensUsed = aiTokensUsed; }
    public String getError() { return error; }
    public void setError(String error) { this.error = error; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public boolean isCancelRequested() { return cancelRequested; }
    public void setCancelRequested(boolean cancelRequested) { this.cancelRequested = cancelRequested; }
    public Instant getAvailableAt() { return availableAt; }
    public void setAvailableAt(Instant availableAt) { this.availableAt = availableAt; }
    public String getLeaseOwner() { return leaseOwner; }
    public void setLeaseOwner(String leaseOwner) { this.leaseOwner = leaseOwner; }
    public Instant getLeaseUntil() { return leaseUntil; }
    public void setLeaseUntil(Instant leaseUntil) { this.leaseUntil = leaseUntil; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
    public Long getVersion() { return version; }
}

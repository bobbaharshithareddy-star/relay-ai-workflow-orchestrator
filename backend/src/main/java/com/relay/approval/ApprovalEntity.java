package com.relay.approval;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * A human decision record. The engine's approval gate is a query over these rows; nothing produced by an
 * AI node can create or modify one - only the approval API can decide it.
 */
@Entity
@Table(name = "approvals", indexes = {
        @Index(name = "idx_approvals_status", columnList = "status,created_at"),
        @Index(name = "idx_approvals_run", columnList = "run_id")
})
public class ApprovalEntity {

    @Id
    @Column(length = 40)
    private String id;

    @Column(name = "run_id", nullable = false, length = 40)
    private String runId;

    @Column(name = "workflow_id", nullable = false, length = 100)
    private String workflowId;

    @Column(name = "node_id", nullable = false, length = 100)
    private String nodeId;

    @Column(name = "step_sequence", nullable = false)
    private int stepSequence;

    @Column(length = 4000)
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ApprovalStatus status;

    @Column(name = "decided_by", length = 100)
    private String decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decision_comment", length = 1000)
    private String comment;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }
    public String getWorkflowId() { return workflowId; }
    public void setWorkflowId(String workflowId) { this.workflowId = workflowId; }
    public String getNodeId() { return nodeId; }
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }
    public int getStepSequence() { return stepSequence; }
    public void setStepSequence(int stepSequence) { this.stepSequence = stepSequence; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public ApprovalStatus getStatus() { return status; }
    public void setStatus(ApprovalStatus status) { this.status = status; }
    public String getDecidedBy() { return decidedBy; }
    public void setDecidedBy(String decidedBy) { this.decidedBy = decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public void setDecidedAt(Instant decidedAt) { this.decidedAt = decidedAt; }
    public String getComment() { return comment; }
    public void setComment(String comment) { this.comment = comment; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}

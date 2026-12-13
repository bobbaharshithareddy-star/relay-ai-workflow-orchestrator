package com.relay.run;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * One node execution in a run - the trace row. {@code sequence} is the execution order (node ids repeat
 * when a run loops). The unique (run_id, sequence) constraint guarantees one step row per cursor position,
 * which is what makes resume-after-crash deterministic.
 */
@Entity
@Table(name = "steps",
        uniqueConstraints = @UniqueConstraint(name = "uq_steps_run_seq", columnNames = {"run_id", "seq"}),
        indexes = @Index(name = "idx_steps_run", columnList = "run_id,seq"))
public class StepEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false, length = 40)
    private String runId;

    @Column(name = "node_id", nullable = false, length = 100)
    private String nodeId;

    @Column(name = "node_type", nullable = false, length = 40)
    private String nodeType;

    @Column(name = "seq", nullable = false)
    private int sequence;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StepStatus status;

    @Column(nullable = false)
    private int attempt;

    @Column(name = "resolved_input", length = 1_000_000)
    private String resolvedInput;

    @Column(name = "output_json", length = 1_000_000)
    private String output;

    /** Extra diagnostics: per-attempt errors, AI attempts (raw output + schema errors), etc. */
    @Column(name = "detail_json", length = 1_000_000)
    private String detail;

    @Column(name = "error_message", length = 4000)
    private String error;

    @Column(name = "tokens_prompt")
    private Integer tokensPrompt;

    @Column(name = "tokens_completion")
    private Integer tokensCompletion;

    @Column(name = "idempotency_key", length = 200)
    private String idempotencyKey;

    @Column(name = "approval_id", length = 40)
    private String approvalId;

    @Column(name = "resume_at")
    private Instant resumeAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    public Long getId() { return id; }
    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }
    public String getNodeId() { return nodeId; }
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }
    public String getNodeType() { return nodeType; }
    public void setNodeType(String nodeType) { this.nodeType = nodeType; }
    public int getSequence() { return sequence; }
    public void setSequence(int sequence) { this.sequence = sequence; }
    public StepStatus getStatus() { return status; }
    public void setStatus(StepStatus status) { this.status = status; }
    public int getAttempt() { return attempt; }
    public void setAttempt(int attempt) { this.attempt = attempt; }
    public String getResolvedInput() { return resolvedInput; }
    public void setResolvedInput(String resolvedInput) { this.resolvedInput = resolvedInput; }
    public String getOutput() { return output; }
    public void setOutput(String output) { this.output = output; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
    public String getError() { return error; }
    public void setError(String error) { this.error = error; }
    public Integer getTokensPrompt() { return tokensPrompt; }
    public void setTokensPrompt(Integer tokensPrompt) { this.tokensPrompt = tokensPrompt; }
    public Integer getTokensCompletion() { return tokensCompletion; }
    public void setTokensCompletion(Integer tokensCompletion) { this.tokensCompletion = tokensCompletion; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public String getApprovalId() { return approvalId; }
    public void setApprovalId(String approvalId) { this.approvalId = approvalId; }
    public Instant getResumeAt() { return resumeAt; }
    public void setResumeAt(Instant resumeAt) { this.resumeAt = resumeAt; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
    public Long getDurationMs() { return durationMs; }
    public void setDurationMs(Long durationMs) { this.durationMs = durationMs; }
}

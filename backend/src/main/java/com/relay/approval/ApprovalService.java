package com.relay.approval;

import com.relay.common.ApiException;
import com.relay.run.RunRepository;
import com.relay.run.RunStatus;
import com.relay.run.StepEntity;
import com.relay.run.StepRepository;
import com.relay.run.StepStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
public class ApprovalService {

    private static final Logger log = LoggerFactory.getLogger(ApprovalService.class);

    private final ApprovalRepository approvals;
    private final RunRepository runs;
    private final StepRepository steps;
    private final Clock clock;

    public ApprovalService(ApprovalRepository approvals, RunRepository runs, StepRepository steps, Clock clock) {
        this.approvals = approvals;
        this.runs = runs;
        this.steps = steps;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ApprovalEntity> list(String status) {
        if (status == null || status.isBlank() || "all".equalsIgnoreCase(status)) {
            return approvals.findAllByOrderByCreatedAtDesc();
        }
        try {
            return approvals.findByStatusOrderByCreatedAtAsc(ApprovalStatus.valueOf(status.toUpperCase()));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid_status", "Unknown approval status '" + status + "'");
        }
    }

    @Transactional(readOnly = true)
    public ApprovalEntity get(String id) {
        return approvals.findById(id).orElseThrow(() -> ApiException.notFound("Approval", id));
    }

    /** Approve: record the decision, then re-queue the run so the worker resumes past the approval node. */
    @Transactional
    public ApprovalEntity approve(String id, String by, String comment) {
        ApprovalEntity a = get(id);
        Instant now = clock.instant();
        if (approvals.decide(id, ApprovalStatus.APPROVED, by, now, comment) == 0) {
            throw alreadyDecided(a);
        }
        int moved = runs.leaveWaitingApproval(a.getRunId(), RunStatus.QUEUED, now, null, null, null);
        if (moved == 0) {
            // The run is no longer waiting (e.g. cancelled concurrently) - roll the decision back.
            throw ApiException.conflict("run_not_waiting", "Run '" + a.getRunId() + "' is not waiting for approval");
        }
        log.info("Approval {} approved by {}; run {} re-queued", id, by, a.getRunId());
        return get(id);
    }

    /** Reject: record the decision and end the run cancelled. */
    @Transactional
    public ApprovalEntity reject(String id, String by, String comment) {
        ApprovalEntity a = get(id);
        Instant now = clock.instant();
        if (approvals.decide(id, ApprovalStatus.REJECTED, by, now, comment) == 0) {
            throw alreadyDecided(a);
        }
        String reason = "Approval " + id + " at node '" + a.getNodeId() + "' rejected by " + by;
        if (runs.leaveWaitingApproval(a.getRunId(), RunStatus.CANCELLED, now, now, reason, "approval_rejected") == 0) {
            throw ApiException.conflict("run_not_waiting", "Run '" + a.getRunId() + "' is not waiting for approval");
        }
        for (StepEntity s : steps.findByRunIdAndStatus(a.getRunId(), StepStatus.WAITING)) {
            s.setStatus(StepStatus.CANCELLED);
            s.setError(reason);
            s.setFinishedAt(now);
            if (s.getStartedAt() != null) s.setDurationMs(now.toEpochMilli() - s.getStartedAt().toEpochMilli());
            s.setOutput(com.relay.common.Json.write(com.relay.common.Json.object().put("decision", "rejected").put("decided_by", by)));
            steps.save(s);
        }
        log.info("Approval {} rejected by {}; run {} cancelled", id, by, a.getRunId());
        return get(id);
    }

    private static ApiException alreadyDecided(ApprovalEntity a) {
        return ApiException.conflict("approval_already_decided",
                "Approval '" + a.getId() + "' is already " + a.getStatus().api());
    }
}

package com.relay.approval;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface ApprovalRepository extends JpaRepository<ApprovalEntity, String> {

    List<ApprovalEntity> findByStatusOrderByCreatedAtAsc(ApprovalStatus status);

    List<ApprovalEntity> findAllByOrderByCreatedAtDesc();

    List<ApprovalEntity> findByRunIdOrderByCreatedAtAsc(String runId);

    /** The approval gate: has a human approved an approval node earlier in this run? */
    boolean existsByRunIdAndStatus(String runId, ApprovalStatus status);

    /** Decide exactly once: only a PENDING approval can change state. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ApprovalEntity a set a.status = :decision, a.decidedBy = :by, a.decidedAt = :at, a.comment = :comment
            where a.id = :id and a.status = com.relay.approval.ApprovalStatus.PENDING""")
    int decide(@Param("id") String id, @Param("decision") ApprovalStatus decision, @Param("by") String by,
               @Param("at") Instant at, @Param("comment") String comment);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ApprovalEntity a set a.status = com.relay.approval.ApprovalStatus.CLOSED, a.decidedAt = :at,
                   a.decidedBy = :by, a.comment = 'run cancelled'
            where a.runId = :runId and a.status = com.relay.approval.ApprovalStatus.PENDING""")
    int closePendingForRun(@Param("runId") String runId, @Param("by") String by, @Param("at") Instant at);
}

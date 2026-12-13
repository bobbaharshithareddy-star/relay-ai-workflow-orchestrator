package com.relay.run;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface RunRepository extends JpaRepository<RunEntity, String> {

    List<RunEntity> findByWorkflowIdOrderByCreatedAtDesc(String workflowId, Pageable page);

    List<RunEntity> findByStatusOrderByCreatedAtDesc(RunStatus status, Pageable page);

    List<RunEntity> findByWorkflowIdAndStatusOrderByCreatedAtDesc(String workflowId, RunStatus status, Pageable page);

    List<RunEntity> findAllByOrderByCreatedAtDesc(Pageable page);

    /** Queue poll: runs that are ready to be worked on and not leased by a live worker. */
    @Query("""
            select r.id from RunEntity r
            where r.status in :statuses and r.availableAt <= :now
              and (r.leaseUntil is null or r.leaseUntil < :now)
            order by r.availableAt asc""")
    List<String> findClaimable(@Param("statuses") Collection<RunStatus> statuses, @Param("now") Instant now, Pageable page);

    /**
     * Atomic claim (compare-and-set on the lease). Returns 1 if this worker won the run, 0 if another
     * worker got there first. Safe with multiple workers on the same database.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update RunEntity r set r.leaseOwner = :owner, r.leaseUntil = :until, r.version = r.version + 1
            where r.id = :id and r.status in :statuses and r.availableAt <= :now
              and (r.leaseUntil is null or r.leaseUntil < :now)""")
    int claim(@Param("id") String id, @Param("owner") String owner, @Param("until") Instant until,
              @Param("now") Instant now, @Param("statuses") Collection<RunStatus> statuses);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update RunEntity r set r.leaseUntil = :until where r.id = :id and r.leaseOwner = :owner")
    int renewLease(@Param("id") String id, @Param("owner") String owner, @Param("until") Instant until);

    /** Boot-time recovery for single-node deployments: forget leases held by the previous (dead) process. */
    @Modifying
    @Query("update RunEntity r set r.leaseOwner = null, r.leaseUntil = null where r.status in :statuses and r.leaseUntil is not null")
    int clearLeases(@Param("statuses") Collection<RunStatus> statuses);

    long countByStatus(RunStatus status);

    /** Cancels a queued run only if no worker has claimed it. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update RunEntity r set r.status = com.relay.run.RunStatus.CANCELLED, r.finishedAt = :now,
                   r.error = :reason, r.errorCode = 'cancelled', r.version = r.version + 1
            where r.id = :id and r.status = com.relay.run.RunStatus.QUEUED
              and (r.leaseUntil is null or r.leaseUntil < :now)""")
    int cancelIfUnclaimed(@Param("id") String id, @Param("now") Instant now, @Param("reason") String reason);

    /** Cooperative cancel: the worker checks this flag between steps. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update RunEntity r set r.cancelRequested = true, r.availableAt = :now where r.id = :id")
    int requestCancel(@Param("id") String id, @Param("now") Instant now);

    /** waiting_approval -> target status, only if the run is still waiting (decided exactly once). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update RunEntity r set r.status = :target, r.availableAt = :now, r.finishedAt = :finishedAt,
                   r.error = :reason, r.errorCode = :errorCode, r.version = r.version + 1
            where r.id = :id and r.status = com.relay.run.RunStatus.WAITING_APPROVAL""")
    int leaveWaitingApproval(@Param("id") String id, @Param("target") RunStatus target, @Param("now") Instant now,
                             @Param("finishedAt") Instant finishedAt, @Param("reason") String reason,
                             @Param("errorCode") String errorCode);
}

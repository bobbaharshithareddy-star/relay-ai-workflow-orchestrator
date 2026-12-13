package com.relay.run;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StepRepository extends JpaRepository<StepEntity, Long> {
    List<StepEntity> findByRunIdOrderBySequenceAsc(String runId);

    Optional<StepEntity> findByRunIdAndSequence(String runId, int sequence);

    List<StepEntity> findByRunIdAndStatus(String runId, StepStatus status);
}

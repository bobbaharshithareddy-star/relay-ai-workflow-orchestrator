package com.relay.engine;

import com.relay.config.RelayProperties;
import com.relay.run.RunRepository;
import com.relay.run.RunStatus;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.management.ManagementFactory;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Background worker: polls the database-backed queue, atomically claims runs (lease = compare-and-set on
 * lease_owner/lease_until) and hands each one to {@link RunEngine} on a small thread pool.
 *
 * <p>Durability: the queue IS the runs table, so queued and in-flight work survives restarts. A worker that
 * dies (kill -9) leaves a lease that expires; on a single-node install the lease is cleared at boot so the
 * restarted worker resumes immediately from the last persisted step.
 */
@Component
public class WorkerLoop {

    private static final Logger log = LoggerFactory.getLogger(WorkerLoop.class);
    private static final Set<RunStatus> CLAIMABLE = EnumSet.of(RunStatus.QUEUED, RunStatus.RUNNING);

    private final RunRepository runs;
    private final RunEngine engine;
    private final RelayProperties props;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final String workerId;
    private final ExecutorService pool;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private volatile boolean ready = false;

    public WorkerLoop(RunRepository runs, RunEngine engine, RelayProperties props, Clock clock, TransactionTemplate tx) {
        this.runs = runs;
        this.engine = engine;
        this.props = props;
        this.clock = clock;
        this.tx = tx;
        this.workerId = "worker-" + ManagementFactory.getRuntimeMXBean().getName() + "-" + UUID.randomUUID().toString().substring(0, 6);
        this.pool = Executors.newFixedThreadPool(Math.max(1, props.worker().threads()), r -> {
            Thread t = new Thread(r, "relay-worker");
            t.setDaemon(true);
            return t;
        });
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!props.worker().enabled()) {
            log.info("Worker disabled (relay.worker.enabled=false) - this instance only serves the API");
            return;
        }
        if (props.worker().reclaimOnStartup()) {
            Integer cleared = tx.execute(s -> runs.clearLeases(CLAIMABLE));
            if (cleared != null && cleared > 0) {
                log.warn("Recovered {} run(s) whose previous worker died mid-flight; they will resume from their last persisted step", cleared);
            }
        }
        ready = true;
        log.info("Worker {} started ({} threads, poll every {} ms)", workerId, props.worker().threads(), props.worker().pollIntervalMs());
    }

    @Scheduled(fixedDelayString = "${relay.worker.poll-interval-ms:500}")
    public void poll() {
        if (!ready) return;
        int free = props.worker().threads() - inFlight.size();
        if (free <= 0) return;
        Instant now = clock.instant();
        List<String> candidates = runs.findClaimable(CLAIMABLE, now, PageRequest.of(0, free * 2));
        for (String runId : candidates) {
            if (inFlight.size() >= props.worker().threads()) break;
            if (inFlight.contains(runId)) continue;
            Instant until = now.plusSeconds(props.worker().leaseSeconds());
            Integer won = tx.execute(s -> runs.claim(runId, workerId, until, now, CLAIMABLE));
            if (won == null || won == 0) continue; // another worker got it
            inFlight.add(runId);
            pool.submit(() -> work(runId));
        }
    }

    private void work(String runId) {
        try {
            engine.process(runId, workerId);
        } catch (Exception e) {
            log.error("[{}] engine error; releasing lease and retrying in 5s", runId, e);
            try {
                tx.executeWithoutResult(s -> runs.findById(runId).ifPresent(r -> {
                    if (!r.isTerminal() && workerId.equals(r.getLeaseOwner())) {
                        r.setLeaseOwner(null);
                        r.setLeaseUntil(null);
                        r.setAvailableAt(clock.instant().plusSeconds(5));
                        runs.save(r);
                    }
                }));
            } catch (Exception inner) {
                log.error("[{}] could not release lease; it will expire on its own", runId, inner);
            }
        } finally {
            inFlight.remove(runId);
        }
    }

    public String workerId() { return workerId; }

    public int inFlightCount() { return inFlight.size(); }

    @PreDestroy
    public void shutdown() throws InterruptedException {
        ready = false;
        pool.shutdown();
        pool.awaitTermination(5, TimeUnit.SECONDS);
    }
}

package com.relay.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.relay.approval.ApprovalEntity;
import com.relay.approval.ApprovalStatus;
import com.relay.catalog.NodeCatalog;
import com.relay.common.Json;
import com.relay.config.RelayProperties;
import com.relay.run.*;
import com.relay.workflow.WorkflowDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The orchestration engine. Drives one claimed run forward node by node from its persisted cursor
 * ({@code current_node_id}, {@code steps_executed}) until it finishes, fails, parks (delay / approval /
 * retry backoff) or is cancelled.
 *
 * <p>Guarantees enforced HERE (never delegated to prompts or AI output):
 * <ul>
 *   <li><b>Step cap</b> - checked before every new node execution.</li>
 *   <li><b>Approval gate</b> - a {@code requires_approval} node only runs if an APPROVED approval row exists for the run.</li>
 *   <li><b>Exactly-once side effects</b> - stable idempotency key per step, persisted before the call and reused on
 *       every retry/resume; completed steps are never re-executed.</li>
 *   <li><b>Snapshot execution</b> - only the run's definition snapshot is executed.</li>
 * </ul>
 */
@Component
public class RunEngine {

    private static final Logger log = LoggerFactory.getLogger(RunEngine.class);

    private final RunStore store;
    private final NodeCatalog catalog;
    private final Map<String, NodeExecutor> executors;
    private final StepRepository stepRepository;
    private final RelayProperties props;
    private final Clock clock;

    public RunEngine(RunStore store, NodeCatalog catalog, List<NodeExecutor> executorList,
                     StepRepository stepRepository, RelayProperties props, Clock clock) {
        this.store = store;
        this.stepRepository = stepRepository;
        this.catalog = catalog;
        this.executors = executorList.stream().collect(Collectors.toMap(NodeExecutor::type, Function.identity()));
        this.props = props;
        this.clock = clock;
    }

    /** Process a run this worker has claimed. Returns when the run is terminal or parked. */
    public void process(String runId, String workerId) {
        while (true) {
            RunEntity run = store.load(runId);
            if (run.isTerminal()) return;

            if (run.isCancelRequested()) {
                store.cancelRun(runId, "Cancelled by operator");
                log.info("[{}] cancelled cooperatively before node '{}'", runId, run.getCurrentNodeId());
                return;
            }
            if (run.getStatus() == RunStatus.WAITING_APPROVAL) {
                store.releaseLease(runId, null);
                return;
            }
            if (run.getStatus() == RunStatus.QUEUED) store.markRunning(runId);

            String nodeId = run.getCurrentNodeId();
            if (nodeId == null) {
                store.succeedRun(runId);
                log.info("[{}] succeeded after {} steps", runId, run.getStepsExecuted());
                return;
            }

            WorkflowDefinition def = new WorkflowDefinition(Json.parse(run.getDefinitionSnapshot()));
            JsonNode node = def.node(nodeId).orElse(null);
            if (node == null) {
                store.failRun(runId, null, "Node '" + nodeId + "' not found in run definition snapshot", "invalid_definition", null, null, null);
                return;
            }
            String type = node.path("type").asText();
            int sequence = run.getStepsExecuted() + 1;

            // Resume point: a step row for this cursor position means a previous attempt (possibly by a
            // worker that died) already started it. Reuse it - and its idempotency key.
            StepEntity step = store.findStep(runId, sequence).orElse(null);
            if (step == null) {
                if (run.getStepsExecuted() >= run.getMaxSteps()) {
                    String msg = "Step cap exceeded: run executed " + run.getStepsExecuted()
                            + " steps (limits.max_steps = " + run.getMaxSteps() + "); stopped before node '" + nodeId + "'";
                    store.failRun(runId, null, msg, "max_steps_exceeded", null, null, null);
                    log.warn("[{}] {}", runId, msg);
                    return;
                }
                boolean readOnlyHttp = "http_request".equals(type)
                        && "GET".equalsIgnoreCase(node.path("params").path("method").asText());
                String key = catalog.isSideEffect(type) && !readOnlyHttp ? idempotencyKey(runId, nodeId, sequence) : null;
                step = store.createStep(runId, nodeId, type, sequence, key);
            } else if (!step.getNodeId().equals(nodeId)) {
                store.failRun(runId, step.getId(), "Trace inconsistency at sequence " + sequence, "internal_error", null, null, null);
                return;
            }

            boolean keepGoing = switch (step.getStatus()) {
                case SUCCEEDED -> { // completed but cursor not advanced (cannot happen: same tx) - advance defensively
                    store.completeStep(runId, step.getId(), Json.parse(step.getOutput()), null,
                            step.getTokensPrompt(), step.getTokensCompletion(),
                            WorkflowDefinition.nextOf(node, Json.parse(step.getOutput()).path("result").asBoolean()));
                    yield true;
                }
                case WAITING -> resumeWaiting(run, step, node);
                case FAILED, CANCELLED -> false;
                case RUNNING, RETRYING -> executeAttempt(run, step, node, workerId);
            };
            if (!keepGoing) return;
        }
    }

    /** Canonical key: stable across retries and crash-resumes; the sequence only separates loop iterations. */
    public static String idempotencyKey(String runId, String nodeId, int sequence) {
        return runId + ":" + nodeId + ":" + sequence;
    }

    private boolean resumeWaiting(RunEntity run, StepEntity step, JsonNode node) {
        String type = step.getNodeType();
        if ("delay".equals(type)) {
            Instant due = step.getResumeAt();
            if (due != null && !clock.instant().isBefore(due)) {
                ObjectNode out = Json.object();
                out.put("resumed_at", clock.instant().toString());
                store.completeStep(run.getId(), step.getId(), out, null, null, null, WorkflowDefinition.nextOf(node, null));
                return true;
            }
            store.suspendForDelay(run.getId(), step.getId(), due == null ? clock.instant() : due);
            return false;
        }
        if ("approval".equals(type)) {
            Optional<ApprovalEntity> a = store.approval(step.getApprovalId());
            if (a.isPresent() && a.get().getStatus() == ApprovalStatus.APPROVED) {
                ObjectNode out = Json.object();
                out.put("decision", "approved");
                out.put("decided_by", a.get().getDecidedBy());
                out.put("decided_at", String.valueOf(a.get().getDecidedAt()));
                out.put("approval_id", a.get().getId());
                store.completeStep(run.getId(), step.getId(), out, null, null, null, WorkflowDefinition.nextOf(node, null));
                log.info("[{}] approval {} granted by {} - resuming", run.getId(), a.get().getId(), a.get().getDecidedBy());
                return true;
            }
            if (a.isPresent() && a.get().getStatus() != ApprovalStatus.PENDING) {
                store.cancelRun(run.getId(), "Approval " + a.get().getId() + " was " + a.get().getStatus().api());
                return false;
            }
            store.parkWaitingApproval(run.getId());
            return false;
        }
        store.failRun(run.getId(), step.getId(), "Step in unexpected waiting state", "internal_error", null, null, null);
        return false;
    }

    private boolean executeAttempt(RunEntity run, StepEntity step, JsonNode node, String workerId) {
        String runId = run.getId();
        String type = step.getNodeType();

        if (!store.renewLease(runId, workerId, clock.instant().plusSeconds(props.worker().leaseSeconds()))) {
            log.warn("[{}] lost lease; another worker owns this run now", runId);
            return false;
        }

        NodeExecutor executor = executors.get(type);
        if (executor == null) {
            store.failRun(runId, step.getId(), "No executor for node type '" + type + "'", "invalid_node_type", null, null, null);
            return false;
        }

        // 1. Resolve templates against persisted state (trigger body + outputs of completed steps).
        JsonNode resolved;
        try {
            resolved = resolveParams(run, node);
        } catch (TemplateResolver.TemplateException e) {
            store.beginAttempt(step.getId(), node.path("params"));
            store.failRun(runId, step.getId(), "Node '" + step.getNodeId() + "': " + e.getMessage(), "template_error", null, null, null);
            return false;
        }

        // 2. Persist the attempt start (with the resolved input) BEFORE any outside call.
        step = store.beginAttempt(step.getId(), resolved);

        // 3. Approval gate - engine logic over Approval rows. No AI output or payload can satisfy it.
        if (catalog.requiresApproval(type) && !store.hasApprovedApproval(runId)) {
            String msg = "Approval gate: node '" + step.getNodeId() + "' (" + type
                    + ") requires an approved approval earlier in this run; none exists. Refusing to execute.";
            store.failRun(runId, step.getId(), msg, "approval_required", null, null, null);
            log.warn("[{}] {}", runId, msg);
            return false;
        }

        // 4. Execute.
        NodeContext ctx = new NodeContext(runId, step.getNodeId(), type, step.getSequence(), step.getAttempt(),
                resolved, step.getIdempotencyKey());
        NodeOutcome outcome;
        try {
            outcome = executor.execute(ctx);
        } catch (StepException e) {
            return handleFailure(run, step, e);
        } catch (RuntimeException e) {
            log.error("[{}] executor crashed on node {}", runId, step.getNodeId(), e);
            return handleFailure(run, step, StepException.permanent("internal_error",
                    "Executor error: " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage())));
        }

        // 5. Persist the outcome.
        if (outcome instanceof NodeOutcome.Completed c) {
            Boolean result = "condition".equals(type) ? c.output().path("result").asBoolean() : null;
            String next = WorkflowDefinition.nextOf(node, result);
            store.completeStep(runId, step.getId(), c.output(), c.detail(),
                    c.tokensPrompt(), c.tokensCompletion(), next);
            return true;
        }
        if (outcome instanceof NodeOutcome.Delay d) {
            store.suspendForDelay(runId, step.getId(), clock.instant().plusSeconds(d.seconds()));
            return false;
        }
        if (outcome instanceof NodeOutcome.AwaitApproval a) {
            ApprovalEntity approval = store.awaitApproval(runId, step.getId(), a.message());
            log.info("[{}] waiting for approval {} at node '{}'", runId, approval.getId(), step.getNodeId());
            return false;
        }
        throw new IllegalStateException("Unknown outcome " + outcome);
    }

    private boolean handleFailure(RunEntity run, StepEntity step, StepException e) {
        ObjectNode detail = attemptLog(step);
        ArrayNode attemptErrors = (ArrayNode) detail.get("attempt_errors");
        attemptErrors.addObject().put("attempt", step.getAttempt()).put("error", e.getMessage())
                .put("code", e.code()).put("transient", e.isTransient()).put("at", clock.instant().toString());
        if (e.detail() != null && e.detail().isObject()) detail.setAll((ObjectNode) e.detail());

        int max = props.retry().maxAttempts();
        if (e.isTransient() && step.getAttempt() < max) {
            long backoff = props.retry().baseBackoffMs() * (1L << (step.getAttempt() - 1)); // 1s, 2s, 4s ...
            Instant retryAt = clock.instant().plusMillis(backoff);
            detail.put("next_retry_at", retryAt.toString());
            store.scheduleRetry(run.getId(), step.getId(), e.getMessage(), detail, retryAt);
            log.info("[{}] node '{}' attempt {}/{} failed ({}); retrying in {} ms",
                    run.getId(), step.getNodeId(), step.getAttempt(), max, e.code(), backoff);
            return false;
        }
        String code = e.isTransient() ? "retries_exhausted" : e.code();
        String msg = "Node '" + step.getNodeId() + "' failed" + (e.isTransient() ? " after " + step.getAttempt() + " attempts" : "")
                + ": " + e.getMessage();
        store.failRun(run.getId(), step.getId(), msg, code, detail, e.tokensPrompt(), e.tokensCompletion());
        log.warn("[{}] {}", run.getId(), msg);
        return false;
    }

    private JsonNode resolveParams(RunEntity run, JsonNode node) throws TemplateResolver.TemplateException {
        JsonNode params = node.path("params");
        if (!params.isObject()) return Json.object();
        ObjectNode context = buildContext(run);
        var spec = catalog.node(node.path("type").asText()).orElseThrow();
        ObjectNode out = Json.object();
        Iterator<Map.Entry<String, JsonNode>> it = params.fields();
        while (it.hasNext()) {
            var e = it.next();
            var p = spec.params().get(e.getKey());
            boolean templatable = p != null && p.templatable();
            out.set(e.getKey(), templatable ? TemplateResolver.resolve(e.getValue(), context) : e.getValue());
        }
        return out;
    }

    /** {trigger: {body}, nodes: {id: {output}}, run: {id, workflow_id}} built from persisted steps only. */
    private ObjectNode buildContext(RunEntity run) {
        ObjectNode ctx = Json.object();
        ctx.putObject("trigger").set("body", Json.parse(run.getInput()));
        ctx.putObject("run").put("id", run.getId()).put("workflow_id", run.getWorkflowId());
        ObjectNode nodes = ctx.putObject("nodes");
        for (StepEntity s : stepsOf(run.getId())) {
            if (s.getStatus() == StepStatus.SUCCEEDED) { // later iterations overwrite earlier ones
                nodes.putObject(s.getNodeId()).set("output", Json.parse(s.getOutput()));
            }
        }
        return ctx;
    }

    private List<StepEntity> stepsOf(String runId) {
        return stepRepository.findByRunIdOrderBySequenceAsc(runId);
    }

    private ObjectNode attemptLog(StepEntity step) {
        JsonNode existing = Json.parse(step.getDetail());
        ObjectNode detail = existing.isObject() ? (ObjectNode) existing.deepCopy() : Json.object();
        if (!detail.has("attempt_errors")) detail.putArray("attempt_errors");
        return detail;
    }
}

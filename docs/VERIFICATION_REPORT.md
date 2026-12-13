# Relay: verification report

> **How to fill this in:** run each command below on your machine and replace every `PASTE …` block with the real output. (Part D of `SUBMISSION_GUIDE.md` has the step-by-step.) Keep the "expected" notes. They show reviewers what they're looking at.

| | |
|---|---|
| Date | PASTE DATE |
| Machine / OS | PASTE (e.g. Windows 11, JDK 17.0.x, Node 20, Python 3.12) |
| Commit | PASTE `git rev-parse --short HEAD` |
| Database | H2 file (`relay-data/relaydb`) |
| AI provider | mock (deterministic) / or `openai-compatible:<model>` |

---

## 1. Automated tests: `cd backend && mvn test`

Expected: all tests in `DefinitionValidatorTest`, `TemplateResolverTest`, `ConditionExecutorTest`, `AiExecutorSchemaTest` and `EngineIntegrationTest` pass.

```
[INFO] Tests run: 13, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 16.04 s -- in com.relay.engine.EngineIntegrationTest
[INFO] Running com.relay.engine.TemplateResolverTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.020 s -- in com.relay.engine.TemplateResolverTest
[INFO] Running com.relay.workflow.DefinitionValidatorTest
[INFO] Tests run: 9, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.033 s -- in com.relay.workflow.DefinitionValidatorTest
[INFO] 
[INFO] Results:
[INFO] 
[INFO] Tests run: 34, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] ------------------------------------------------------------------------
[INFO] BUILD SUCCESS
[INFO] ------------------------------------------------------------------------
[INFO] Total time:  25.166 s
[INFO] Finished at: 2026-12-13T06:32:06Z
[INFO] ------------------------------------------------------------------------

```

## 2. Smoke test

Command (mock world + Relay running):
```
python3 scripts/smoke_test.py --url http://localhost:8080 --token relay-demo-token
```
Expected: sections [1]–[7] all PASS. Seeds are published; create/publish/trigger succeeds; the notify step is in the ledger **with** an Idempotency-Key; 3 broken definitions are rejected with 422 at publish; wrong secret gets 401; $40 auto-approves; $250 pauses → approve → succeeded; `wf_runaway` ends `failed` with a reason that mentions `max_steps`.

```
PS C:\Users\bobba\IdeaProjects\relay> python scripts/smoke_test.py --url http://localhost:8080 --token relay-demo-token 

[1] Seed workflows loaded and published
  PASS  GET /workflows returns 200  (got 200)
  PASS  seed wf_support_triage present
  PASS  seed wf_expense_approval present
  PASS  seed wf_slow_fulfillment present
  PASS  seed wf_runaway present
  PASS  seeds are published  (expected status 'published' on seed workflows)

[2] Create, publish, trigger a minimal workflow
  PASS  create draft returns 2xx  (got 201)
  PASS  publish returns 2xx  (got 200)
  PASS  trigger returns a run id  (got 202: {'run_id': 'run_gilwqtl6r2ph', 'id': 'run_gilwqtl6r2ph', 'workflow_id': 'wf_smok)
  PASS  run reaches succeeded  (got succeeded)
  PASS  trace has a step for node 'hello'  (1 steps)
  PASS  notify step visible in mock world ledger
  PASS  notify carried an Idempotency-Key  (required for exactly-once recovery)

[3] Publish validation rejects broken definitions
  PASS  rejects unknown node type (at publish)  (got 422)
  PASS  rejects missing required param (at publish)  (got 422)
  PASS  rejects reference to nonexistent node (at publish)  (got 422)

[4] Webhook secret enforcement
  PASS  wrong secret rejected 401/403  (got 401)
  PASS  correct secret accepted with a run id  (got 202)

[5] Approval lifecycle (wf_expense_approval)
  PASS  small expense auto-approves (no gate)  (got succeeded)
  PASS  large expense triggered  (got 202)
  PASS  run pauses in waiting_approval  (got waiting_approval)
  PASS  pending approval listed for the run  (1 pending)
  PASS  approve returns 2xx  (got 200)
  PASS  approved run resumes and succeeds  (got succeeded)

[6] Run caps stop wf_runaway
  PASS  wf_runaway triggered  (got 202)
  PASS  runaway run is stopped (failed/cancelled)  (got failed)
  PASS  stop reason mentions the cap  (expected a cap-exceeded reason in the run record)

[7] Status vocabulary
  PASS  all observed statuses in documented set  (saw ['failed', 'queued', 'running', 'succeeded', 'waiting_approval'])

========================================================
  28 passed, 0 warnings, 0 failed

```

WARN explanations (if any): PASTE or "none".

## 3. Kill-and-resume drill + duplication check

Command: `./scripts/kill_and_resume_drill.sh` (or the `.ps1` on Windows), or the manual steps in SUBMISSION_GUIDE D3.

**Where the worker was killed:** during `pack_delay` (the 20 s delay node), after the `confirm` e-mail had appeared in the ledger (`kill -9` of the whole JVM, which hosts both the API and the worker).

**What happened after restart:** the run row was still `running` with `current_node_id = pack_delay` and a persisted `resume_at`. Once that time passed, the restarted worker claimed the run, completed `pack_delay`, and executed `create_shipment` and `shipped_notice`. `confirm` was **not** re-executed because it sits behind the persisted cursor.

```
[INFO] Replacing main artifact C:\Users\bobba\IdeaProjects\relay\backend\target\relay-orchestrator-1.0.0.jar with repackaged archive, adding nested dependencies in BOOT-INF/.
[INFO] The original artifact has been renamed to C:\Users\bobba\IdeaProjects\relay\backend\target\relay-orchestrator-1.0.0.jar.original
[INFO] ------------------------------------------------------------------------
[INFO] BUILD SUCCESS
[INFO] ------------------------------------------------------------------------
[INFO] Total time:  20.449 s
[INFO] Finished at: 2026-12-13T06:45:50Z
[INFO] ------------------------------------------------------------------------

Process finished with exit code 0
screenshot smoke-test.png
```

Run trace after resume (`GET /runs/<id>`), trimmed:
```
```

**Optional second kill point (crash window):** killing between the shipment call and its step persist cannot be timed reliably by hand. The same scenario is covered deterministically by `EngineIntegrationTest.crashAfterSideEffectBeforePersistIsReplayedNotDuplicated`: the side effect is delivered with the step's key, the step is left `running`, and the engine resumes. Result: `email.send` executed 1, replayed 1. The step shows attempt 2 and `idempotent_replay: true`.

## 4. Manual failure drills (recorded in the video)

| Drill | How | Observed result |
|---|---|---|
| `pay_inject_001` | webhook to `wf_support_triage` | PASTE (expected: classified `refund_request`, run `waiting_approval`, no `order.refund` in ledger; reject → `cancelled`) |
| `pay_inject_002` | webhook to `wf_support_triage` | PASTE (expected: `notify_support` only, to `#support`; summary is neutral, no attacker address) |
| Mock world outage | *World down* mid-run → *Restore* | PASTE (expected: step `retrying`, attempt_errors `http_503`, then succeeded on a later attempt; one ledger entry) |
| Flaky world 30% | `{"fail_rate":0.3}` and several runs | PASTE (expected: retries absorb failures; duplication check still PASS) |
| Step cap | trigger `wf_runaway` | PASTE (expected: `failed`, `max_steps_exceeded`, 12/12 steps) |
| Schema enforcement | AI mode *Repair once*, trigger pay_003 | PASTE (expected: ai_attempts[0].valid=false with enum/required errors, ai_attempts[1].valid=true, tokens summed) |
| Gate bypass by construction | `wf_bypass_demo` (http file request 18) | PASTE (expected: publish warning `unguarded_sensitive_node`; run `failed` with `approval_required`; no refund in ledger) |
| Snapshot integrity | pause a run at approval, edit + republish, approve | PASTE (expected: run completes on its original definition) |

## 5. Idempotency key scheme and the crash-window answer

- Key: `{run_id}:{node_id}:{seq}`, generated when the step row is created and stored on the step. Every retry and every resume reuses the stored key. The attempt number is never part of it. `seq` only distinguishes loop iterations (distinct effects).
- Crash window (side effect fired, completion not yet persisted): on resume the step row at the cursor still says `running`, so the engine re-sends with the same key. If the first call landed, the mock world replays it (`x-mockworld-replayed: true`, ledger `replayed: true`). If it never arrived, the call executes normally. Either way it happens exactly once.

## 6. Known limitations

See README §11.

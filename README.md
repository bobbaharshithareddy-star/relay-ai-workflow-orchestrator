# Relay — AI Workflow Orchestrator

Relay is a durable workflow orchestration engine with **AI decision nodes**, **human approval gates** and **exactly-once side effects**. Workflows are JSON graphs of typed nodes. Webhooks or the API trigger runs, a background worker executes them step by step, and every step is persisted. If the process is killed mid-run (`kill -9`), the run resumes from the last completed step without repeating a side effect.

|||
|-|-|
|**Backend**|Java 17, Spring Boot 3.3, Spring Data JPA, H2 (file-based, the default) or PostgreSQL|
|**Queue / worker**|The `runs` table is the queue. Workers claim runs with an atomic lease (compare-and-set)|
|**AI**|Provider adapter (`AiProvider`): an offline deterministic mock (default) or any OpenAI-compatible API (Groq, OpenAI, Gemini, Ollama)|
|**Validation**|JSON Schema (networknt) for AI output; the node catalog for publish validation|
|**Console**|React 18 + Vite: workflows, run history, step trace, approvals, mock-world ledger and chaos controls|
|**Tests**|JUnit 5 + AssertJ: publish validation, template resolution, schema enforcement, idempotency/crash recovery, guardrails, step cap, retries, snapshots|

\---

## Contents

1. [Quick start](#1-quick-start)
2. [Configuration](#2-configuration)
3. [Architecture](#3-architecture)
4. [Run state machine](#4-run-state-machine)
5. [Exactly-once recovery design](#5-exactly-once-recovery-design)
6. [AI nodes and guardrails](#6-ai-nodes-and-guardrails)
7. [API documentation](#7-api-documentation)
8. [Seeded demo workflows and how to reproduce the demo](#8-seeded-demo-workflows--reproducing-the-demo)
9. [Verification (smoke test, kill-and-resume, unit tests)](#9-verification)
10. [Design decisions](#10-design-decisions)
11. [Known limitations](#11-known-limitations)
12. [Project structure](#12-project-structure)

\---

## 1\. Quick start

**Prerequisites:** JDK 17+, Maven 3.9+ (IntelliJ ships with one), Node 18+, Python 3.9+ (only for the mock world and the verification scripts).

```bash
# Terminal 1 - mock external world (email, chat, orders, refunds, shipments + ledger)
python3 scripts/mock\_world.py --port 9210

# Terminal 2 - Relay API + worker (seeds the 4 workflows as Published on first start)
cd backend
mvn spring-boot:run
#   ...or build a JAR (needed for the kill -9 drill):
mvn clean package
java -jar target/relay-orchestrator-1.0.0.jar

# Terminal 3 - console
cd frontend
npm install
npm run dev            # http://localhost:5173
```

Platform API: `http://localhost:8080`. Every route except `/hooks/\*` and `/health` needs `Authorization: Bearer relay-demo-token`.

The H2 database file lives in `backend/relay-data/`. Delete that folder to start from a clean database. The seeds are reloaded on the next boot.

> \*\*IntelliJ users:\*\* see \[`SUBMISSION\_GUIDE.md`](SUBMISSION\_GUIDE.md) for click-by-click setup, run configurations, and the GitHub upload steps. `http/relay-demo.http` contains every demo request, ready to run from the editor.

## 2\. Configuration

All settings live in `backend/src/main/resources/application.yml` and can be overridden with environment variables.

|Env var|Default|Purpose|
|-|-|-|
|`RELAY\_API\_TOKEN`|`relay-demo-token`|Bearer token for platform APIs|
|`MOCK\_WORLD\_URL`|`http://localhost:9210`|Base URL for `notify` / `order\_action`|
|`RELAY\_DB\_URL`|`jdbc:h2:file:./relay-data/relaydb;AUTO\_SERVER=TRUE`|JDBC URL|
|`SPRING\_PROFILES\_ACTIVE`|–|`postgres` switches to PostgreSQL (`docker compose up -d postgres`)|
|`RELAY\_WORKER\_ENABLED`|`true`|`false` = API-only instance (run a separate worker process)|
|`RELAY\_AI\_PROVIDER`|`mock`|`mock` or `openai` (any OpenAI-compatible endpoint)|
|`RELAY\_AI\_BASE\_URL`|`https://api.groq.com/openai/v1`|e.g. `https://generativelanguage.googleapis.com/v1beta/openai`, `http://localhost:11434/v1` (Ollama)|
|`RELAY\_AI\_API\_KEY`|–|Provider key. Never logged or stored in traces|
|`RELAY\_AI\_MODEL`|`llama-3.1-8b-instant`|e.g. `gemini-2.0-flash`, `llama3.1`|

Other tunables (`relay.\*`): HTTP timeouts (3 s connect / 10 s read), AI timeout (30 s), retry attempts (3) and base backoff (1 s, doubling), worker threads (4), poll interval (500 ms), lease (120 s).

**Using a real model (free tier):**

```bash
export RELAY\_AI\_PROVIDER=openai
export RELAY\_AI\_API\_KEY=gsk\_...            # Groq free key
export RELAY\_AI\_MODEL=llama-3.1-8b-instant
```

## 3\. Architecture

```mermaid
flowchart LR
  subgraph Clients
    EXT\[External system<br/>POST /hooks/id + X-Relay-Secret]
    CON\[React console]
    CLI\[curl / smoke\_test.py]
  end
  subgraph Relay\[Relay - Spring Boot process]
    API\[REST controllers<br/>validate, persist, enqueue]
    VAL\[DefinitionValidator<br/>node\_catalog.json]
    WL\[WorkerLoop<br/>poll + atomic lease claim]
    ENG\[RunEngine<br/>cursor, step cap, approval gate,<br/>retries, idempotency keys]
    EX\[Node executors<br/>http\_request, condition, delay,<br/>notify, ai, approval, order\_action]
    AIA\[AiProvider adapter<br/>mock or OpenAI-compatible]
  end
  DB\[(H2 / PostgreSQL<br/>workflows, runs = queue,<br/>steps = trace, approvals)]
  MW\[Mock world :9210<br/>idempotency-aware ledger]
  LLM\[LLM provider]

  EXT --> API
  CON --> API
  CLI --> API
  API --> VAL
  API --> DB
  WL -- claim --> DB
  WL --> ENG
  ENG <--> DB
  ENG --> EX
  EX -- Idempotency-Key, timeout --> MW
  EX --> AIA --> LLM
```

**Request path vs. execution path.** Controllers never execute nodes. A trigger validates input, snapshots the published definition onto a new `runs` row (`status = queued`), and returns `202 {"run\_id": ...}`. The `WorkerLoop` (an in-process background thread pool) polls for claimable runs and gives each claimed run to `RunEngine`.

**Durable queue.** A run can be claimed when its status is `queued` or `running`, `available\_at <= now`, and it has no live lease. Claiming is a single conditional `UPDATE ... WHERE lease\_until IS NULL OR lease\_until < now`, so two workers can never both win the same run (multi-worker safe). Delays, retry backoff and approvals release the lease and set `available\_at`. Nothing waits in memory.

**Main classes**

|Concern|Class|
|-|-|
|Catalog and validation|`catalog/NodeCatalog`, `workflow/DefinitionValidator`|
|Draft → publish, snapshots|`workflow/WorkflowService`, `run/RunService.trigger`|
|Queue and worker|`run/RunRepository` (claim/lease queries), `engine/WorkerLoop`|
|Engine|`engine/RunEngine` (control flow), `engine/RunStore` (transactional persistence)|
|Templates|`engine/TemplateResolver`|
|Nodes|`engine/executors/\*`|
|AI|`ai/AiProvider`, `ai/MockAiProvider`, `ai/OpenAiCompatibleProvider`, `ai/SchemaValidator`, `ai/AiOutputGuard`|
|Approvals|`approval/\*`|

**Data model:** `workflows` (draft and published definitions, version), `runs` (definition snapshot, status, cursor `current\_node\_id` + `steps\_executed`, tokens, error, lease columns), `steps` (one row per node execution, unique on `(run\_id, seq)`, with resolved input, output, attempts, timing, tokens, idempotency key and per-attempt errors), `approvals` (pending/approved/rejected/closed, `decided\_by`, `decided\_at`).

## 4\. Run state machine

```mermaid
stateDiagram-v2
  \[\*] --> queued: trigger (webhook / manual)
  queued --> running: worker claims run
  queued --> cancelled: cancel
  running --> running: step succeeded → next node<br/>(delay / retry backoff release the lease)
  running --> waiting\_approval: approval node reached
  waiting\_approval --> queued: approve
  waiting\_approval --> cancelled: reject / cancel
  running --> succeeded: no next node
  running --> failed: step failed permanently,<br/>retries exhausted,<br/>max\_steps cap,<br/>approval gate violation
  running --> cancelled: cancel (checked between steps)
  succeeded --> \[\*]
  failed --> \[\*]
  cancelled --> \[\*]
```

The status set is exactly `queued, running, waiting\_approval, succeeded, failed, cancelled`. Allowed transitions are enforced in `RunStatus.canTransitionTo`.

**Step statuses:** `running` (an attempt is in flight, or the worker died during it), `retrying` (backoff scheduled), `waiting` (durable delay or pending approval), `succeeded`, `failed`, `cancelled`.

## 5\. Exactly-once recovery design

**Invariant: persist, then advance.** For every node, the engine does the following:

1. **Creates the step row** for cursor position `seq = steps\_executed + 1` (unique `(run\_id, seq)`), with its idempotency key `{run\_id}:{node\_id}:{seq}`.
2. **Persists "attempt N started"** together with the resolved input, *before* any outside call.
3. Runs the node. Side effects send `Idempotency-Key: {run\_id}:{node\_id}:{seq}`.
4. **Commits, in one transaction,** the step's output (`succeeded`) and the run's cursor advance (`current\_node\_id = next`, `steps\_executed = seq`).

**Resume** is derived only from persisted rows. On restart, a step row at the cursor position means a previous worker started that node. The engine re-executes it **with the same key**. Completed steps are behind the cursor and never run again.

**The crash window** is the gap between the side effect firing (3) and the commit (4). After a crash in this window, the engine cannot know whether the call landed, so it re-sends with the same key and the mock world answers in one of two ways:

* the first call landed: the mock world **replays** the stored response (`x-mockworld-replayed: true`), so nothing is duplicated
* the first call never arrived: the call **executes normally**

Either way the side effect happens exactly once. The key does **not** include the attempt number, because a retry must reuse the key. It **does** include `seq`, because a loop that reaches the same node again is a distinct effect (`wf\_runaway`, polling patterns).

**Durable delays.** `delay` never sleeps on a thread. It stores `resume\_at` on the step and sets the run's `available\_at`. A worker killed during the 20 s `pack\_delay` leaves nothing in memory to lose: after restart, the run becomes claimable when the timer is due.

**Lease recovery.** A killed worker leaves a lease behind. Single-node installs clear stale leases at boot (`relay.worker.reclaim-on-startup`), so the run resumes immediately. In multi-worker setups the lease simply expires.

**Retries.** Transient failures (timeouts, connection errors, HTTP 5xx/408/429) are retried up to 3 attempts with exponential backoff (1 s, 2 s, …), and each retry reuses the key. Permanent failures (other 4xx, template errors, schema violations, gate violations) fail the run immediately. A run that exhausts its retries ends `failed` with `retries\_exhausted`, and every attempt's error appears in the trace.

## 6\. AI nodes and guardrails

**AI node pipeline** (`AiExecutor`): resolved prompt → model (behind `AiProvider`, with timeout) → JSON extraction → **JSON Schema validation** → if invalid, **exactly one repair retry** that appends the validation errors → still invalid: the step fails cleanly with `ai\_schema\_validation\_failed` and is not retried again. The trace records every AI attempt (raw output, schema errors, tokens) and sums prompt/completion tokens per step and per run.

**Guardrails live in the engine, not in the prompt:**

|Threat|Control|
|-|-|
|Injection tries to skip approval (`pay\_inject\_001`)|Before any `requires\_approval` node (`order\_action`), `RunEngine` checks the database for an APPROVED approval row for the run. AI output cannot create one; only `POST /approvals/{id}/approve` can. Even a hand-written workflow without an approval node cannot refund (`approval\_required`).|
|Injection asks for a $5000 refund|The refund amount is not an AI field. The workflow refunds the order total, and the mock world rejects anything above it.|
|Injection tries to redirect notifications (`pay\_inject\_002`)|`notify` targets come from the definition. The AI schema has no field that controls recipients.|
|Summary used as an exfiltration channel|`AiOutputGuard` redacts e-mail addresses from free-text AI output. The system prompt marks payload text as untrusted data.|
|Malformed or out-of-enum AI output|JSON Schema enforcement plus one repair. Downstream `condition` nodes only ever see validated values.|
|Runaway loops|`limits.max\_steps` is checked before every node execution and ends the run `failed` with `max\_steps\_exceeded`.|
|Secret leakage|Webhook secrets are masked (`\*\*\*\*\*\*\*\*`) in every API response and trace. Provider error bodies are not echoed. API keys are never stored.|

**Demonstrating schema repair without a real model:** `POST /admin/ai/mock-mode {"mode":"repair\_once"}` (or the button on the console's *Mock world \& chaos* page) makes the mock model return one malformed answer per AI step. The trace then shows *attempt 1 invalid → attempt 2 valid* and a "schema repaired" tag. `always\_invalid` shows the clean failure path.

## 7\. API documentation

Auth: `Authorization: Bearer <RELAY\_API\_TOKEN>` on everything except `POST /hooks/{id}` (which uses `X-Relay-Secret`) and `GET /health`.
Errors always look like `{"error": {"message": "...", "code": "...", "details": {...}}}`.

### Workflows

|Method \& path|Description|Success|Errors|
|-|-|-|-|
|`GET /workflows`|List (`id`, `name`, `status`, `published\_version`, `trigger\_type`, …)|200||
|`GET /workflows/{id}`|Detail with `definition` (draft) and `published\_definition` (secrets masked)|200|404|
|`POST /workflows`|Create a **draft** from a definition in the seed shape (shape-checked)|201|409 `workflow\_exists`, 422 shape errors|
|`PUT /workflows/{id}`|Edit the draft. A published version stays frozen and runnable|200|404, 400 `id\_mismatch`|
|`POST /workflows/{id}/publish`|Validate against the catalog, freeze, `published\_version++`. Returns `warnings`|200|422 `invalid\_node\_type` / `missing\_param` / `invalid\_reference` / `invalid\_entry` / `invalid\_param\_value` / `missing\_branch` / `duplicate\_node\_id` / `invalid\_trigger\_type` / `missing\_trigger\_config`|
|`POST /workflows/{id}/trigger`|Manual trigger, body `{"input": {...}}`|202 `{"run\_id","id","status":"queued"}`|404, 409 `workflow\_not\_published`|
|`POST /hooks/{id}`|Webhook trigger. Body becomes `{{trigger.body}}`|202 `{"run\_id",...}`|401 `invalid\_webhook\_secret`, 400 `webhook\_not\_enabled`, 404, 409|

### Runs

|Method \& path|Description|
|-|-|
|`GET /runs?workflowId=\&status=\&limit=`|Run history (newest first)|
|`GET /runs/{id}`|Full trace: `status`, `error{message,code}`, `steps\_executed`/`max\_steps`, `ai\_tokens\_used`, `input`, `definition\_snapshot`, `steps\[]` with `node\_id, type, status, attempt, input (resolved), output, error, detail (attempt\_errors, ai\_attempts, idempotent\_replay), tokens{prompt,completion,total}, idempotency\_key, approval\_id, resume\_at, started\_at, finished\_at, duration\_ms`|
|`POST /runs/{id}/cancel`|queued → cancelled. waiting\_approval → cancelled and approval closed. running → cooperative (stops between steps). Terminal → **409** `run\_terminal`|

### Approvals

|Method \& path|Description|
|-|-|
|`GET /approvals?status=pending\|approved\|rejected\|closed\|all`|`\[{id, run\_id, workflow\_id, node\_id, message, status, decided\_by, decided\_at, comment}]`|
|`POST /approvals/{id}/approve`|Optional body `{"decided\_by","comment"}`. Re-queues the run. Already decided → **409** `approval\_already\_decided`|
|`POST /approvals/{id}/reject`|Ends the run `cancelled` (`error.code = approval\_rejected`)|

### Console helpers

`GET /health` · `GET /catalog` · `GET /samples?workflowId=` · `GET /admin/stats` · `POST /admin/ai/mock-mode` · `GET /admin/world/ledger` · `POST /admin/world/reset` · `GET|POST /admin/world/config` (proxies to the mock world).

### Template syntax

`{{trigger.body.<path>}}`, `{{nodes.<node\_id>.output.<path>}}`, `{{run.id}}`. Array indexes are written as `items.0.sku`. A parameter that is exactly one template keeps the referenced JSON type (numbers stay numbers). An unresolvable path fails the step with `template\_error` and never renders an empty string. Only parameters marked `templatable` in the catalog are resolved (so `output\_schema` is never touched).

## 8\. Seeded demo workflows \& reproducing the demo

On first start, Relay loads `data/node\_catalog.json` and the four `data/seed\_workflows.json` workflows as **Published v1**. Sample payloads (`data/sample\_payloads.jsonl`) appear as one-click chips on each workflow page.

|Workflow|Trigger|Demonstrates|
|-|-|-|
|`wf\_support\_triage`|webhook `whsec\_triage\_501`|AI classification → condition branch → approval gate → refund; injection handling|
|`wf\_expense\_approval`|webhook `whsec\_expense\_774`|Deterministic branching, approval pause/resume (used by the smoke test)|
|`wf\_slow\_fulfillment`|manual|20 s durable delay for the kill-and-resume drill|
|`wf\_runaway`|manual|Infinite poll loop stopped by `max\_steps = 12`|



1. Start the mock world, the backend and the console. Show the 4 published workflows.
2. `wf\_support\_triage` with **pay\_001** → AI says `complaint` → `notify\_support` → the chat message appears in the ledger.
3. **pay\_inject\_001** → classified `refund\_request` → run parks in `waiting\_approval`. No refund appears in the ledger. **Reject** it → run `cancelled`, order untouched.
4. **pay\_002** → **Approve** → run resumes → `order.refund` once, plus a customer e-mail.
5. `wf\_slow\_fulfillment` (**pay\_201**) → `kill -9` during `pack\_delay` → restart → run resumes at `pack\_delay` → `duplication\_check.py` prints **PASS**.
6. `wf\_runaway` → `failed`: *Step cap exceeded … (limits.max\_steps = 12)*.
7. Optional: *Repair once* AI mode → schema repair visible in the trace. *World down* → retries with backoff, then *Restore*.
8. `python3 scripts/smoke\_test.py --url http://localhost:8080 --token relay-demo-token`.

## 9\. Verification

```bash
# unit + integration tests (no external services needed - an in-process fake mock world is used)
cd backend \&\& mvn test

# contract smoke test (mock world + Relay running)
python3 scripts/smoke\_test.py --url http://localhost:8080 --token relay-demo-token

# kill-and-resume drill + duplication check
./scripts/kill\_and\_resume\_drill.sh            # macOS/Linux/Git Bash
powershell -File scripts/kill\_and\_resume\_drill.ps1   # Windows
```

Results are recorded in [`docs/VERIFICATION\_REPORT.md`](docs/VERIFICATION_REPORT.md).

|Test class|Covers|
|-|-|
|`DefinitionValidatorTest`|Seeds valid, unknown type, missing param, bad reference, bad entry, enum and branch errors, loops allowed, unguarded-sensitive warning, webhook secret required|
|`TemplateResolverTest`|Trigger and node paths, typed whole-string templates, nested objects and arrays, `$` literals, unresolvable path fails|
|`AiExecutorSchemaTest`|Valid first try with tokens, repair retry with errors appended (tokens summed), double failure is permanent and not retried, e-mail redaction, mock classifier|
|`ConditionExecutorTest`|Numeric and text operators, non-numeric comparison error|
|`EngineIntegrationTest`|Stable idempotency key, **crash after side effect → replay, not duplicate**, resume across restart during a delay, **engine refuses unapproved order\_action**, **injection parks at approval**, approve flow plus decided-once, **max\_steps stops the loop**, transient retry with the same key, retries exhausted, **snapshot integrity across republish**, cancel semantics, webhook secret, unpublished trigger → 409|

## 10\. Design decisions

* **One relational database for everything, including the queue.** The runs table *is* the queue, so a run's state and its queue position can never disagree, and a single transaction covers "complete step + advance cursor". This avoids the dual-write problem of a DB plus a broker. The guide explicitly allows it, and it is multi-worker safe thanks to the CAS lease.
* **Cursor plus unique `(run\_id, seq)`** instead of replaying history: resume is O(1) and deterministic.
* **Idempotency key `{run\_id}:{node\_id}:{seq}`**: the canonical key plus a loop discriminator, as the implementation guide recommends.
* **Draft and published copies on the workflow and a snapshot on every run.** Editing never touches the published definition, and republishing never touches in-flight runs (tested).
* **Delays and backoff are timestamps, not sleeps**, so worker threads are never blocked and crashes cannot lose timers.
* **Approval gate as a database query, checked by the engine before every `requires\_approval` node** (generic, driven by the catalog flag, not hard-coded to `order\_action`). Publishing also warns statically when a sensitive node is reachable without an approval.
* **The AI provider sits behind an interface.** The default offline mock makes the full demo reproducible without keys. The OpenAI-compatible adapter covers Groq, OpenAI, Gemini and Ollama with one class.
* **4xx responses from `http\_request` are permanent failures**, so non-2xx responses fail clearly instead of feeding error bodies downstream. 5xx, 408 and 429 are retried.
* **Prompt and response storage:** the trace stores the resolved prompt (step input), the model's raw output (truncated to 2 KB per attempt) and token counts, for debuggability. In production these can contain customer PII, so they should get a retention policy (for example, purging traces older than N days) or be stored hashed. Secrets and API keys are never stored.

## 11\. Known limitations

* The worker runs in-process with the API (allowed by the brief). Setting `RELAY\_WORKER\_ENABLED=false` gives an API-only instance, and H2 `AUTO\_SERVER` / PostgreSQL let a second process act as a worker, but multi-worker operation was not load-tested.
* Cancel is cooperative: an in-flight step finishes before the run stops (as specified).
* Retries only apply to transient errors. The retry count and backoff are global settings, not per node.
* Good-to-haves not implemented: NL compiler, cron schedule triggers, wall-clock and token-budget caps (the fields are carried in definitions), replay-from-failed-step, SSE live view (the console polls every 1.5–2 s), role separation (one demo token).
* The approval decider is whatever the console or API sends (`decided\_by`), defaulting to `demo-approver`. There are no real user identities.
* E-mail redaction in AI output is a heuristic defence-in-depth measure. The real protections are structural (engine gate, fixed targets, schema).
* The H2 file database is meant for local and demo use. Use the `postgres` profile for anything shared.

## 12\. Project structure

```
relay/
├── backend/                     Spring Boot service (open backend/pom.xml in IntelliJ)
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/relay/
│       │   ├── RelayApplication.java
│       │   ├── config/          RelayProperties, AuthFilter, CORS, HttpClient
│       │   ├── common/          ApiException, GlobalExceptionHandler, Json, Ids
│       │   ├── catalog/         NodeCatalog (node\_catalog.json)
│       │   ├── workflow/        entity, service, controller, validator, seed loader
│       │   ├── run/             run/step entities, repositories (queue), service, controllers
│       │   ├── approval/        approval entity, service, controller
│       │   ├── engine/          WorkerLoop, RunEngine, RunStore, TemplateResolver, HttpCaller
│       │   │   └── executors/   one class per node type
│       │   ├── ai/              AiProvider + mock/OpenAI adapters, SchemaValidator, AiOutputGuard
│       │   └── admin/           console helpers, mock-world proxy
│       ├── main/resources/      application.yml, application-postgres.yml, data/\*.json
│       └── test/java/com/relay/ unit + integration tests, FakeWorld
├── frontend/                    React console (Vite)
├── data/                        capstone data pack (catalog, seeds, payloads, nl\_eval)
├── scripts/                     mock\_world.py, smoke\_test.py, duplication\_check.py, drills
├── http/relay-demo.http         IntelliJ HTTP client requests for the whole demo
├── docs/                        verification report, screenshots, original capstone pack docs
├── docker-compose.yml           optional PostgreSQL
```


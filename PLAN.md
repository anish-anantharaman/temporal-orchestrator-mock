# Task: Build a configurable, schema-agnostic mock of the OM Top-Level Orchestrator, scoped up to handing work to ODM's Temporal task queue

## Context
ODM (Order Deviation Management) is being built as a SEPARATE microservice with its own Temporal workers. It is NOT part of this repo.
In production, the OM Top-Level Orchestrator Workflow (owned by another team) receives `deviationDetected` from OE/OEP and starts ODM's W1 `DeviationIntakeWorkflow` as a Temporal Child Workflow on ODM's task queue (namespace `om`, default queue `odm-intake-task-queue`). W1 returns an ACK (ACCEPTED with deviationId, or REJECTED with errors). The Orchestrator forwards the ACK to OE/OEP and sets order state DEVIATION_HOLD.

We do NOT own the real Orchestrator. Build a stub of ONLY that part: everything up to placing the W1 child workflow on ODM's task queue and receiving its ACK. The ODM service's worker will poll that queue and execute W1. At integration time we swap this stub for the real Orchestrator by configuration only, with no ODM code changes.

## Scope
IN scope:
- ONE REST endpoint that accepts the deviation payload and starts the stub orchestrator workflow.
- The stub workflow starts W1 as a child on ODM's task queue, waits for and records the ACK, and sets simulated order state.
- Configuration, sample payloads, tests, local runtime, docs.

OUT of scope (do NOT build):
- Any other REST endpoints (no status, batch, fixture, config or override endpoints).
- Any ODM workflow, worker, activity or business logic (validation, dedup, rules, persistence).
- Fake ODM services/modules in main code.
- W2/W4 interactions (deviationStatusUpdate, onDeviationUpdate, requestOrderModification, onOepConfirmation), Solace, OEP, OLM.

## Stack
Kotlin, Gradle (Kotlin DSL), Temporal Java SDK, Spring Boot with temporal-spring-boot-starter, Jackson. JUnit 5 + temporal-testing.
First inspect the repo. If a build setup, versions or conventions already exist, follow them.

## Core principle: the payload is schema-agnostic
The endpoint must accept ANY valid JSON object as the deviation payload, e.g. `{ "abc": "def" }`, and hand it to ODM unchanged (apart from optional orchestrator-ID injection, see config).
- Treat the payload as opaque JSON (Jackson `ObjectNode`). No typed payload DTOs anywhere in this repo.
- Start W1 with an **untyped child stub**: `Workflow.newUntypedChildWorkflowStub(workflowType, options)`. Pass the `ObjectNode` as the single argument and read the result as `JsonNode`. The stub needs no compile-time dependency on ODM.
- The only checks are "is a JSON object" and "within the configurable max size". Real validation is ODM's job.

## The single endpoint
`POST {api.path}` (default `/deviations`), `Content-Type: application/json`. The request body IS the deviation payload: no wrapper, no extra fields.
- Body not a JSON object (array, string, number, invalid JSON) → 400 with a short error message.
- Body over `payload.maxSizeBytes` → 413.
- Otherwise start `OrchestratorStubWorkflow` and respond according to `api.responseMode`:
  - `ASYNC` (default): return 202 immediately with `{ orchestratorWorkflowId, orchestratorRunId, odmWorkflowId, odmTaskQueue, namespace }`.
  - `WAIT_FOR_ACK`: wait up to `api.ackWaitTimeout` for the stub workflow to record the ACK, then return 200 with the above plus `{ ackStatus, deviationId, errors, rawAck, orderState }`. If the timeout passes first, return 202 with the IDs and `ackStatus: "PENDING"` (the workflow keeps running).
- Failure to reach Temporal → 503.
- The response never echoes secrets. Log the orchestrator workflow ID and ODM workflow ID on every request.

## Stub workflow: `OrchestratorStubWorkflow`
- Workflow method `run(input: StubRunInput): StubRunResult`. `StubRunInput` holds the payload (`ObjectNode`) plus the fully resolved config snapshot for this run. Resolve config in the REST/starter layer, not inside the workflow, so config changes never cause non-determinism in running workflows.
- Steps:
  1. Optionally inject this orchestrator's workflow ID into the payload (config `payload.orchestratorId.*`), so ODM can signal back later.
  2. Build the W1 workflow ID from the configured template, using values read via configured JSON pointers (fallbacks when missing).
  3. Start W1 as an untyped child on the configured namespace + task queue with the configured ChildWorkflowOptions.
  4. Wait for the child result, bounded only by configured timeouts.
  5. Interpret the ACK via configured pointers: ACCEPTED → order state `DEVIATION_HOLD`; REJECTED → order state unchanged + record errors; missing/unknown → follow `result.onUnknown`. Record a simulated "ACK forwarded to OE/OEP" and "order visibility DEVIATION_HOLD" event (state + log only).
  6. On child failure or timeout, record the failure type and message, and complete with state `INTAKE_FAILED`.
- Query `getState` (used by `WAIT_FOR_ACK` and visible via Temporal UI/CLI): order state, payload exactly as sent, W1 workflowId/runId, task queue used, raw + interpreted ACK, failure details, timestamps.

## Configuration
`application.yml` + Spring profiles + env vars only (no per-request overrides). Use `@ConfigurationProperties` with validation and fail fast on invalid config at startup.
- `api`: `path` (default `/deviations`), `responseMode = ASYNC | WAIT_FOR_ACK` (default ASYNC), `ackWaitTimeout` (default 10s).
- `temporal`: target host, namespace, stub's own task queue, TLS on/off + cert paths.
- `odm.intake`: workflow type name (default `DeviationIntakeWorkflow`), namespace (default `om`), task queue (default `odm-intake-task-queue`), workflow-ID template (default `odm-intake-{orderId}-{category}-{level}`).
- `odm.intake.childOptions`: workflowExecutionTimeout, workflowRunTimeout, workflowTaskTimeout, retry policy (attempts, intervals, backoff, non-retryable types), ParentClosePolicy, WorkflowIdReusePolicy, CancellationType. Defaults are unset/unbounded where Temporal allows, so a run can wait for an ODM worker that isn't up yet.
- `payload.paths.<key>`: a JSON Pointer for each placeholder used in ID templates (defaults `/orderId`, `/category`, `/level`). The fallback per key is `UUID` (deterministic `Workflow.randomUUID()`) or a configured constant.
- `payload.orchestratorId`: `mode = NONE | FIELD | ENVELOPE` (default FIELD), `pointer` (default `/orchestratorWorkflowId`), `overwrite` (default false), and an envelope shape for ENVELOPE mode.
- `payload.template`: optional base JSON file, deep-merged under the request body. Default none.
- `payload.maxSizeBytes` (default 1 MB).
- `result`: `paths.status` (default `/status`), `paths.deviationId` (default `/deviationId`), `paths.errors` (default `/errors`), `acceptedValue` (default `ACCEPTED`), `rejectedValue` (default `REJECTED`), `onUnknown = TREAT_AS_ACCEPTED | TREAT_AS_REJECTED | FAIL`.
- `stub.workflowIdTemplate` for the orchestrator's own ID (default `om-order-{orderId}-{uuid}`).
- Provide profiles: `local` (Temporal dev server, ASYNC), `local-wait` (WAIT_FOR_ACK), and an `integration` template for a shared Temporal environment.

## Sample payloads
`samples/*.json`, plain JSON files used with curl, not loaded by the app: `minimal.json` (`{ "abc": "def" }`), `realistic.json`, `missing-fields.json`, `duplicate-same-order.json`, `nested-and-unicode.json`.

## Tests
Use `TestWorkflowEnvironment` with time skipping, plus Spring MockMvc/WebTestClient for the endpoint. Register a throwaway W1 implementation ONLY in the test source set, under the configured type name on the configured queue, accepting/returning `JsonNode` and controlled per test (return ACCEPTED / REJECTED / unknown / throw / never complete). Cover:
- POST `{ "abc": "def" }` → W1 receives it on the configured queue, with fallback IDs.
- The payload received by W1 equals the request body as a JSON tree (nested, arrays, nulls, unicode), plus the injected orchestrator ID in each injection mode.
- The W1 workflow ID matches the template. Missing pointers use fallbacks.
- ACCEPTED → DEVIATION_HOLD. REJECTED → errors recorded. Each `onUnknown` mode. Child failure/timeout → INTAKE_FAILED.
- ASYNC returns 202 with IDs. WAIT_FOR_ACK returns 200 with the ACK, or 202 PENDING after timeout.
- No worker on the ODM queue: the run stays waiting (times out only if configured).
- Posting the same orderId/category/level twice follows the configured WorkflowIdReusePolicy.
- Non-object/invalid JSON → 400, oversized → 413, Temporal unreachable → 503.
- Changing type name, queue, pointers, templates or response mode in config changes behavior with no code change.

## Local runtime and docs
- `docker-compose.yml`: Temporal dev server + UI + this stub.
- `README.md`: every config key with default and meaning; curl examples for each sample file (including `minimal.json`); a duplicate-test example (posting the same file twice); how to see run state and pending W1 tasks on `odm-intake-task-queue` in Temporal UI/CLI; how to run the separate ODM service's worker against the same Temporal; how to switch from this stub to the real Orchestrator.
- `ODM_CONTRACT.md`: exactly what the ODM service must implement to be picked up: namespace, task queue, workflow type name, input (one JSON object argument), expected result shape (configurable pointers), DataConverter expectations (Jackson, recommend `FAIL_ON_UNKNOWN_PROPERTIES = false`), workflow-ID format, and the injected orchestrator-ID field.
- `OPEN_QUESTIONS.md`: every assumption about the real Orchestrator (ID formats, child options, ACK shape, how the orchestrator ID reaches ODM, how W2/W4 will signal back later).

## Rules
- Workflow code must be deterministic: no I/O, randomness, system time or threads inside workflows. Use `Workflow.currentTimeMillis` and `Workflow.randomUUID`.
- No hardcoded field names, workflow/type names, queues, IDs, paths or durations outside config defaults.
- Nothing in main code that the real Orchestrator wouldn't do at this boundary.
- Before coding, show me a short plan (module layout, config schema with defaults, endpoint behavior, test list) and wait for my OK.
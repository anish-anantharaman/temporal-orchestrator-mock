# OM Orchestrator stub

A configurable, **schema-agnostic mock of the OM Top-Level Orchestrator**, scoped to one boundary: it accepts a deviation payload over REST, starts ODM's `DeviationIntakeWorkflow` (W1) as a Temporal **child workflow on ODM's task queue**, waits for the ACK, and records a simulated order state. It contains no ODM logic. The ODM service (separate repo) runs its own worker against the same Temporal.

```
curl ──POST /deviations──▶ stub REST ──start──▶ OrchestratorStubWorkflow ──child──▶ [odm-intake-task-queue] ──▶ ODM worker (W1)
                                                      │◀────────────── ACK (ACCEPTED / REJECTED) ──────────────────┘
                                                      └─ order state DEVIATION_HOLD (simulated), ACK "forwarded" (log/state only)
```

Stack: Kotlin on Java 25, Gradle Kotlin DSL, Spring Boot 4.2, Temporal Java SDK 1.41, Jackson.

## Quick start

```bash
docker compose up --build            # Temporal dev server (namespace "om") + UI + this stub
open http://localhost:8233           # Temporal UI
curl -i -X POST localhost:8080/deviations -H 'Content-Type: application/json' -d @samples/minimal.json
```

Without Docker: `temporal server start-dev --namespace om`, then `SPRING_PROFILES_ACTIVE=local ./gradlew bootRun`.
Run the tests with `./gradlew test` (no Temporal server needed; they use Temporal's in-process test server).

The stub starts even if Temporal is down; requests then return 503 until it is back.

## The endpoint

`POST {api.path}` (default `/deviations`), `Content-Type: application/json`. **The body is the deviation payload**: no wrapper, no extra fields. Any JSON object is accepted and handed to W1 unchanged (apart from the optional orchestrator-ID injection).

| Situation | Response |
|---|---|
| Body is not a JSON object (array, string, number, invalid JSON, trailing garbage, empty) | `400` `{ "error": "..." }` |
| Body larger than `payload.maxSizeBytes` | `413` |
| Content type is not JSON | `415` |
| Temporal unreachable | `503` |
| `api.responseMode = ASYNC` | `202` `{ orchestratorWorkflowId, orchestratorRunId, odmWorkflowId, odmTaskQueue, namespace }` |
| `WAIT_FOR_ACK`, ACK recorded in time | `200`: the above plus `ackStatus, deviationId, errors, rawAck, orderState` (`failureType`/`failureMessage` if intake failed). Null fields are omitted. |
| `WAIT_FOR_ACK`, timeout first | `202` with the IDs and `ackStatus: "PENDING"` (the workflow keeps running) |

Each request logs `orchestratorWorkflowId` and `odmWorkflowId`.

## Samples (`samples/`, plain files for curl, not loaded by the app)

```bash
URL=localhost:8080/deviations
post() { curl -i -X POST "$URL" -H 'Content-Type: application/json' --data-binary @"$1"; }

post samples/minimal.json               # { "abc": "def" }: any object works; IDs fall back to UUIDs
post samples/realistic.json             # a realistic deviationDetected
post samples/missing-fields.json        # no orderId/category/level: fallbacks kick in
post samples/nested-and-unicode.json    # deep nesting, nulls, empty containers, unicode, escapes
```

**Duplicate test.** Post the same file twice; both runs use the same W1 workflow ID (`odm-intake-ORD-DUPLICATE-1-DELAY-MEDIUM`), so the outcome is decided by `odm.intake.childOptions.workflowIdReusePolicy`:

```bash
post samples/duplicate-same-order.json
post samples/duplicate-same-order.json
# Unset: Temporal/SDK default. In our tests the second child start is refused (WorkflowExecutionAlreadyStarted)
# and the second run ends INTAKE_FAILED. Make it explicit with one of:
ODM_INTAKE_CHILDOPTIONS_WORKFLOWIDREUSEPOLICY=ALLOW_DUPLICATE        # both start W1
ODM_INTAKE_CHILDOPTIONS_WORKFLOWIDREUSEPOLICY=REJECT_DUPLICATE       # second is INTAKE_FAILED
```

## Seeing what happened (Temporal UI / CLI)

- **Run state**: UI → namespace `om` → workflow `om-order-…` → *Queries* → `getState`. It returns the order state, the payload exactly as sent, what W1 received, W1's workflowId/runId, the task queue, raw and interpreted ACK, failure details, simulated events and timestamps.
  ```bash
  temporal workflow query --namespace om --workflow-id <orchestratorWorkflowId> --type getState
  temporal workflow list  --namespace om
  ```
- **Pending W1 tasks** (no ODM worker running yet): `temporal task-queue describe --namespace om --task-queue odm-intake-task-queue` shows no pollers; in the UI open *Task Queues* → `odm-intake-task-queue`. The W1 child shows as *Running* with a scheduled task. The stub run stays open until a worker polls (unless you configured child timeouts).
  ```bash
  temporal workflow describe --namespace om --workflow-id odm-intake-<orderId>-<category>-<level>
  ```

## Running the separate ODM service against the same Temporal

Start the ODM service with its worker pointed at the same Temporal (`localhost:7233`), namespace `om`, polling `odm-intake-task-queue` and registering `DeviationIntakeWorkflow` as described in [`ODM_CONTRACT.md`](ODM_CONTRACT.md). If the stub already placed W1 tasks on the queue, the worker picks them up as soon as it starts.

Use `docker compose up temporal` to run only the Temporal server and start the stub with `bootRun`, or give your ODM container the compose network.

## Switching from this stub to the real Orchestrator

Nothing in ODM changes. Stop the stub and let the real Orchestrator start W1 as a child on the same namespace/queue/type (see [`ODM_CONTRACT.md`](ODM_CONTRACT.md)). Before that, the open points in [`OPEN_QUESTIONS.md`](OPEN_QUESTIONS.md) need confirming, in particular the child options, the workflow ID format and how the orchestrator ID reaches ODM (set `payload.orchestratorId.mode=NONE` if it does not come in the payload). Integration with a shared Temporal: use the `integration` profile and environment variables only.

## Configuration

Spring Boot configuration only: `application.yaml`, profiles and environment variables. There are **no per-request overrides**. Invalid configuration stops startup with every problem listed (bad pointer, template placeholder without a `payload.paths` entry, non-positive duration, half a TLS key pair, ...).

Env var form: upper-case, no separators, e.g. `ODM_INTAKE_TASKQUEUE`, `API_RESPONSEMODE`, `ODM_INTAKE_CHILDOPTIONS_PARENTCLOSEPOLICY`.

Profiles: `local` (Temporal dev server, ASYNC), `local-wait` (WAIT_FOR_ACK), `integration` (shared environment template, with env vars). Activate with `SPRING_PROFILES_ACTIVE`.

### `api`
| Key | Default | Meaning |
|---|---|---|
| `api.path` | `/deviations` | URL of the single endpoint (also set in `application.yaml`, which the mapping reads) |
| `api.responseMode` | `ASYNC` | `ASYNC`: 202 at once. `WAIT_FOR_ACK`: wait for the ACK |
| `api.ackWaitTimeout` | `10s` | Max wait in `WAIT_FOR_ACK` before answering 202 `PENDING` |

### `temporal` (this stub's own connection)
| Key | Default | Meaning |
|---|---|---|
| `temporal.target` | `localhost:7233` | Temporal frontend |
| `temporal.namespace` | `om` | Namespace of the stub workflow and its worker |
| `temporal.taskQueue` | `om-orchestrator-stub-task-queue` | The stub's own task queue (not ODM's) |
| `temporal.requestTimeout` | `10s` | Timeout (with retries) of client calls; also how long a request takes to turn into 503 when Temporal is down |
| `temporal.connectionEnabled` | `true` | `false` creates no client/worker (used by tests) |
| `temporal.tls.enabled` | `false` | Use TLS |
| `temporal.tls.clientCertPath` / `clientKeyPath` | none | mTLS client certificate and PKCS8 key; set together |
| `temporal.tls.serverCaPath` | none | CA certificate to trust (default: JVM trust store) |

### `odm.intake` (where W1 goes)
| Key | Default | Meaning |
|---|---|---|
| `odm.intake.workflowType` | `DeviationIntakeWorkflow` | W1's workflow type name |
| `odm.intake.namespace` | `om` | Namespace to start the child in |
| `odm.intake.taskQueue` | `odm-intake-task-queue` | ODM's queue |
| `odm.intake.workflowIdTemplate` | `odm-{orderId}-{deviationKey}-{deviationStatus}-intake` | W1's workflow ID. Each `{key}` must be defined in `payload.paths`, or be `{uuid}`, or a reserved placeholder: `{deviationKey}` (SHA-256 hex of the values at `payload.uniqueKey.fields`, joined by `-`; a missing value is empty but keeps its slot) and `{deviationStatus}` (always `started`) |

### `odm.intake.childOptions` (all unset by default, meaning Temporal's defaults, i.e. unbounded and no retry)
| Key | Meaning |
|---|---|
| `workflowExecutionTimeout`, `workflowRunTimeout`, `workflowTaskTimeout` | Child timeouts (durations such as `30s`, `5m`, `1h`) |
| `retry.maximumAttempts` (0 = unlimited), `retry.initialInterval`, `retry.backoffCoefficient` (≥ 1), `retry.maximumInterval`, `retry.nonRetryableTypes` (list) | Child retry policy. Absent = no retry policy |
| `parentClosePolicy` | `TERMINATE` \| `REQUEST_CANCEL` \| `ABANDON` |
| `workflowIdReusePolicy` | `ALLOW_DUPLICATE` \| `ALLOW_DUPLICATE_FAILED_ONLY` \| `REJECT_DUPLICATE` \| `TERMINATE_IF_RUNNING` |
| `cancellationType` | `TRY_CANCEL` \| `WAIT_CANCELLATION_COMPLETED` \| `ABANDON` |

### `payload`
| Key | Default | Meaning |
|---|---|---|
| `payload.paths.<key>.pointer` | `orderId`→`/orderId`, `category`→`/category`, `level`→`/level` | JSON Pointer read for the placeholder `{key}` in ID templates. Only scalars count. Note: defining `payload.paths` replaces the three defaults |
| `payload.paths.<key>.fallback` | `UUID` | Used when the pointer finds nothing: `UUID` = random UUID, anything else = that constant |
| `payload.orchestratorId.mode` | `FIELD` | `NONE`, `FIELD` (add the ID as a field), `ENVELOPE` (wrap the payload) |
| `payload.orchestratorId.pointer` | `/orchestratorWorkflowId` | FIELD: where the ID is put (nested pointers create objects) |
| `payload.orchestratorId.overwrite` | `false` | FIELD: replace an existing value |
| `payload.orchestratorId.envelope.idPointer` / `payloadPointer` | `/orchestratorWorkflowId` / `/payload` | ENVELOPE: shape of the wrapper |
| `payload.template` | none | Path to a JSON object file deep-merged **under** the request body (the body wins; arrays are replaced). Loaded at startup |
| `payload.maxSizeBytes` | `1048576` | Larger bodies get 413 |

### `result` (reading W1's ACK)
| Key | Default | Meaning |
|---|---|---|
| `result.paths.status` / `deviationId` / `errors` | `/status` / `/deviationId` / `/errors` | JSON Pointers into the ACK |
| `result.acceptedValue` / `rejectedValue` | `ACCEPTED` / `REJECTED` | Status values. ACCEPTED → order `DEVIATION_HOLD`; REJECTED → order unchanged, errors recorded |
| `result.onUnknown` | `FAIL` | Missing/unrecognised ACK: `TREAT_AS_ACCEPTED`, `TREAT_AS_REJECTED`, or `FAIL` (run ends `INTAKE_FAILED`) |

### `stub`
| Key | Default | Meaning |
|---|---|---|
| `stub.workflowIdTemplate` | `om-order-{orderId}-{uuid}` | The stub orchestrator's own workflow ID; same placeholder rules, `{uuid}` is a fresh UUID |

## Design notes

- **Opaque payload.** The payload is a Jackson 2 `ObjectNode` everywhere; there are no payload DTOs. W1 is started with an **untyped child stub**, so the stub has no compile-time dependency on ODM. Floats keep their exact decimal form.
- **Config is resolved per request, outside the workflow.** The REST layer builds an immutable snapshot (`StubRunInput`) so config changes can never cause non-determinism in running workflows. As a consequence, both workflow IDs are computed there too (see `OPEN_QUESTIONS.md` #3).
- **Deterministic workflow.** It only uses `Workflow.*` APIs; failures of W1 become state (`INTAKE_FAILED`), never workflow failures.
- **Dependencies beyond Spring Boot:** `temporal-sdk` (the point of the exercise); `jackson-module-kotlin`, `jackson-datatype-jsr310`, `jackson-datatype-jdk8` (Temporal's converter is Jackson 2 while Spring MVC 4.x uses Jackson 3, and the Kotlin data classes of the run snapshot need them); `spring-boot-starter-validation` (validated config); tests add `temporal-testing` and `kotlin-test-junit5`. The `temporal-spring-boot-starter` is deliberately **not** used: explicit wiring in `config/TemporalConfig.kt` is ~30 lines and avoids auto-configuration risk on Spring Boot 4.
- **Layout:** `api` (controller, DTOs, error mapping) → `service` (validation, planning, Temporal access) → `workflow` (deterministic orchestration) with `config` (properties, wiring) and `support` (pure JSON/ID helpers).

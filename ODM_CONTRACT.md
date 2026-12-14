# ODM contract: what the ODM service must implement to be picked up

The OM Orchestrator (this stub today, the real one later) starts ODM's W1 as a **Temporal child workflow**. All values below are the stub's defaults; every one is a config key (see `README.md`), so they can change without code changes on either side.

| Item | Default | Config key |
|---|---|---|
| Temporal namespace | `om` | `odm.intake.namespace` |
| Task queue the ODM worker must poll | `odm-intake-task-queue` | `odm.intake.taskQueue` |
| Workflow type name | `DeviationIntakeWorkflow` | `odm.intake.workflowType` |
| Workflow ID | `odm-{orderId}-{sha}-started-intake`: `orderId` = `/deviationDetail/orderDetail/orderNumber` as is; `sha` = lowercase SHA-256 of `deliveryId-uniquePaymentField-cduId-consignmentId-orderLineNo-detectedOn` (payload values exactly as sent; a missing field is empty but keeps its `-`). Deterministic: the same deviation always gets the same ID | `odm.intake.workflowIdTemplate` + `payload.paths.*` + `payload.uniqueKey.fields` |

## Registering W1

The workflow **type name** must equal the configured name. With the Java SDK this is the interface method name unless you override it:

```java
@WorkflowInterface
public interface DeviationIntakeWorkflow {
    @WorkflowMethod            // type name = "DeviationIntakeWorkflow"
    JsonNode intake(JsonNode deviation);
}
```

(or `@WorkflowMethod(name = "DeviationIntakeWorkflow")`). The worker must poll `odm-intake-task-queue` in namespace `om`.

## Input

**Exactly one argument: a JSON object**, the deviation payload the caller POSTed, unchanged, with one optional addition: the orchestrator's workflow ID (below). The schema is ODM's concern; the stub does not validate beyond "is a JSON object" and a size limit (`payload.maxSizeBytes`, default 1 MB).

Declare the parameter as `JsonNode`/`ObjectNode`/`Map<String,Object>`, or a typed class if ODM's DataConverter ignores unknown properties.

## Injected orchestrator ID

So ODM can signal the orchestrator back later (W2/W4, out of scope here), the stub adds its own workflow ID to the payload (`payload.orchestratorId`):

| `mode` | Result |
|---|---|
| `FIELD` (default) | `{ ...payload, "orchestratorWorkflowId": "<id>" }`. The field is set at `payload.orchestratorId.pointer` (JSON Pointer; nested paths are created). An existing value is kept unless `overwrite=true`. |
| `ENVELOPE` | `{ "orchestratorWorkflowId": "<id>", "payload": { ...payload } }`. Pointers: `envelope.idPointer`, `envelope.payloadPointer`. |
| `NONE` | Nothing is injected. |

The real Orchestrator may deliver this differently. See `OPEN_QUESTIONS.md`.

## Result (the ACK)

W1 returns a JSON object. The stub reads it through configurable pointers:

| Meaning | Default pointer | Notes |
|---|---|---|
| Status | `/status` | `ACCEPTED` (`result.acceptedValue`) or `REJECTED` (`result.rejectedValue`) |
| Deviation ID | `/deviationId` | Present when ACCEPTED |
| Errors | `/errors` | Present when REJECTED (any JSON) |

```json
{ "status": "ACCEPTED", "deviationId": "DEV-123" }
{ "status": "REJECTED", "errors": [ { "code": "MISSING_ORDER_ID", "message": "..." } ] }
```

Anything else (no result, a different status, a non-object) is an *unknown* ACK and follows `result.onUnknown` (`FAIL` by default; `TREAT_AS_ACCEPTED` / `TREAT_AS_REJECTED` also available).

W1 should **return** promptly after intake, not run for the whole deviation lifecycle: the orchestrator is waiting on this result to ACK OE/OEP. A thrown failure or a timeout puts the stub run in `INTAKE_FAILED`.

## DataConverter

The stub uses Jackson with the default `json/plain` encoding. ODM should use the SDK's default JSON converter (Jackson) as well, and is recommended to set `FAIL_ON_UNKNOWN_PROPERTIES = false` so that extra fields (such as the injected orchestrator ID) never break deserialization. Any custom converter, codec or encryption on ODM's side must also be applied on the orchestrator side. Today the stub has none.

Payload numbers keep their exact decimal representation (`10.50` stays `10.50`).

## Workflow ID reuse

The stub builds W1's ID from the template and the payload, so **posting the same deviation (same `uniqueKey` fields) twice starts W1 with the same ID twice**. What happens next is `odm.intake.childOptions.workflowIdReusePolicy`. Unset means the Temporal/SDK default, which in the test server refuses the second start (`WorkflowExecutionAlreadyStarted`, the stub run ends `INTAKE_FAILED`). Set `ALLOW_DUPLICATE` to let both through. Deduplication proper is ODM's job.

## Child options the stub applies (all optional, unset by default)

`workflowExecutionTimeout`, `workflowRunTimeout`, `workflowTaskTimeout`, `retry` (maximumAttempts, initialInterval, backoffCoefficient, maximumInterval, nonRetryableTypes), `parentClosePolicy`, `workflowIdReusePolicy`, `cancellationType`. With nothing set, the child waits indefinitely for an ODM worker to appear on the queue.

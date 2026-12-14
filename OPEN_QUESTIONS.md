# Open questions and assumptions about the real Orchestrator

The real OM Top-Level Orchestrator is owned by another team. Everything below is something this stub **assumes**. Each one is configurable where possible, so confirming the real behavior should be a config change.

## Identifiers

1. **Orchestrator workflow ID format.** Assumed `om-order-{orderId}-{uuid}` (`stub.workflowIdTemplate`). Does the real one embed the order ID, and is it unique per deviation or per order?
2. **W1 workflow ID format.** Assumed `odm-intake-{orderId}-{category}-{level}` (`odm.intake.workflowIdTemplate`). Which payload fields does it use, and where are they in the real deviation schema? (`payload.paths.*`; today they are `/orderId`, `/category`, `/level`.) What happens when they are missing? The stub generates a UUID. In the real Orchestrator that may be a rejection.
3. **Resolved when the request arrives, not inside the workflow.** The stub resolves both IDs in the REST layer, so ASYNC can answer with `odmWorkflowId` immediately and so config changes never affect running workflows. The workflow receives the finished ID. The real Orchestrator, which has no REST step, would derive it inside its workflow.
4. **Same IDs posted twice.** The stub follows `workflowIdReusePolicy` (unset: whatever Temporal/SDK does, which in our tests is refusing the duplicate with `WorkflowExecutionAlreadyStarted`). Which policy does the real Orchestrator use? Is ODM expected to deduplicate or does the Orchestrator reject duplicates?

## Child workflow options

5. **Timeouts.** None are set, so a run waits forever for an ODM worker. What does the real Orchestrator use (execution/run/task timeouts)?
6. **Retry policy.** None is set (no child retries). Does the real Orchestrator retry W1 on failure? Which error types are non-retryable?
7. **ParentClosePolicy.** Left to Temporal's default (`TERMINATE`). The real one is more likely `ABANDON` or `REQUEST_CANCEL`, since W1 holds the deviation. If the parent closes while W1 is running, `TERMINATE` kills ODM's intake.
8. **CancellationType**: left to Temporal's default (`WAIT_CANCELLATION_COMPLETED`).
9. **Namespace.** The stub starts W1 in `odm.intake.namespace` (default `om`). Is W1 really in the same namespace as the Orchestrator? Cross-namespace child workflows may not be supported in the target environment. The stub's own namespace is `temporal.namespace`, default `om` as well.
10. **Is the ACK W1's return value?** Assumed yes: W1 completes with the ACK, and the Orchestrator waits on the child result. If the real design uses a signal or a first activity result instead, the stub's "wait for the child result" step changes.

## ACK shape

11. **Field names and values.** Assumed `/status` = `ACCEPTED` | `REJECTED`, `/deviationId`, `/errors` (`result.*`). Confirm with ODM's contract (`ODM_CONTRACT.md`).
12. **Unknown ACKs.** The stub defaults to `onUnknown = FAIL` (the run becomes `INTAKE_FAILED`). The real Orchestrator may reject, retry or treat it as accepted.
13. **Order states.** The stub only knows `NEW`, `DEVIATION_HOLD` and `INTAKE_FAILED`. In particular: is a REJECTED ack really "order unchanged", and what does the real Orchestrator do with the order when intake *fails* (timeout, W1 crash)? `INTAKE_FAILED` is a stub-only state.
14. **"ACK forwarded to OE/OEP"** and **"order visibility DEVIATION_HOLD"** are simulated as state and log events only; there is no Solace/OEP/OLM.

## Payload

15. **Real schema.** The stub accepts any JSON object. Does the real Orchestrator wrap, enrich or validate the payload, or add metadata (correlation IDs, timestamps, source system)? Only the orchestrator ID is injected here.
16. **Content type / transport.** Assumed JSON only, and `deviationDetected` arriving from OE/OEP via REST. In production it arrives through the Orchestrator's own trigger.
17. **Size limit.** 1 MB (`payload.maxSizeBytes`) is an assumption. Temporal itself limits a payload to roughly 2 MB per argument.

## How the orchestrator ID reaches ODM

18. **Injection.** Assumed as a payload field (`FIELD`) with an `ENVELOPE` alternative. Other options: a workflow memo or search attribute on the child, a signal after start, or ODM reading the parent from workflow info (`Workflow.getInfo().getParentWorkflowId()`, which is available to W1 for free, since W1 is a child). If the real Orchestrator relies on the parent info, then `payload.orchestratorId.mode=NONE` is the correct setting and ODM needs no payload field.

## Later interactions (out of scope, but they shape the design)

19. **W2/W4 signalling.** Assumed ODM signals the orchestrator workflow by ID, either an external workflow stub from an ODM workflow (`Workflow.newExternalWorkflowStub`) or a client. Signal names, payloads and the orchestrator's handlers (`deviationStatusUpdate`, `onDeviationUpdate`, `requestOrderModification`, `onOepConfirmation`) are unknown. The stub completes right after the ACK, so it **cannot receive signals**. A real Orchestrator stays open for the order's lifetime. If the signal-back design is confirmed, the stub will have to stay running.
20. **Run lifetime.** The stub's run ends after the ACK. The real orchestrator workflow likely runs until the order completes, and the order state would then live in that workflow (or elsewhere), not a workflow result.

package com.example.demo

import com.fasterxml.jackson.databind.JsonNode
import io.temporal.common.converter.EncodedValues
import io.temporal.failure.ApplicationFailure
import io.temporal.workflow.DynamicWorkflow
import io.temporal.workflow.Workflow
import java.util.concurrent.CopyOnWriteArrayList

/** What the throwaway W1 does when it is called. Set per test. */
sealed interface W1Behavior {
    data class Reply(val value: JsonNode?) : W1Behavior
    data class Fail(val message: String, val type: String = "TestFailure") : W1Behavior
    data object Hang : W1Behavior
}

data class W1Call(val workflowType: String, val workflowId: String, val taskQueue: String, val input: JsonNode?)

/** Shared state of the throwaway W1. Test source set only; never part of the shipped stub. */
object FakeOdm {
    @Volatile var behavior: W1Behavior = W1Behavior.Reply(null)
    val calls = CopyOnWriteArrayList<W1Call>()

    fun reset() {
        behavior = W1Behavior.Reply(null)
        calls.clear()
    }
}

/** Registered as a dynamic workflow, so it answers to whatever type name the config asks for. */
class FakeIntakeWorkflow : DynamicWorkflow {
    override fun execute(args: EncodedValues): Any? {
        val info = Workflow.getInfo()
        if (!Workflow.isReplaying()) {
            FakeOdm.calls += W1Call(info.workflowType, info.workflowId, info.taskQueue, args.get(0, JsonNode::class.java))
        }
        return when (val behavior = FakeOdm.behavior) {
            is W1Behavior.Reply -> behavior.value
            is W1Behavior.Fail -> throw ApplicationFailure.newFailure(behavior.message, behavior.type)
            W1Behavior.Hang -> {
                Workflow.await { false }
                null
            }
        }
    }
}

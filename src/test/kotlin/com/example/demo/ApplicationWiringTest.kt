package com.example.demo

import com.example.demo.service.StubWorkflowLauncher
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import com.example.demo.workflow.StubRunInput

/** Boots the real Spring context (without a Temporal connection) to prove the wiring and the configurable path. */
@SpringBootTest(properties = ["temporal.connection-enabled=false", "api.path=/custom-deviations"])
@AutoConfigureMockMvc
class ApplicationWiringTest(@Autowired private val mockMvc: MockMvc) {

    @MockitoBean
    private lateinit var launcher: StubWorkflowLauncher

    @Test
    fun `the endpoint is mounted at the configured path`() {
        `when`(launcher.start(anyString(), anyNonNull(StubRunInput::class.java))).thenReturn("run-1")

        mockMvc.perform(post("/custom-deviations").contentType(MediaType.APPLICATION_JSON).content("""{"abc":"def"}"""))
            .andExpect(status().isAccepted)
            .andExpect(jsonPath("$.orchestratorRunId").value("run-1"))
            .andExpect(jsonPath("$.odmTaskQueue").value("odm-intake-task-queue"))

        mockMvc.perform(post("/deviations").contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isNotFound)
    }
}

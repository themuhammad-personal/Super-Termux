package com.termux.zerocore.ai.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZtAgentAiGoogleOAuthHelperTest {

    @Test
    fun acceptsOnlyTheExpectedGlobalVertexChatCompletionsEndpoint() {
        assertTrue(
            ZtAgentAiGoogleOAuthHelper.isValidVertexEndpoint(
                "https://aiplatform.googleapis.com/v1/projects/my-project-123/locations/global/endpoints/openapi/chat/completions"
            )
        )
    }

    @Test
    fun rejectsPlaceholderAndMalformedProjectIds() {
        assertFalse(
            ZtAgentAiGoogleOAuthHelper.isValidVertexEndpoint(
                "https://aiplatform.googleapis.com/v1/projects/PROJECT_ID/locations/global/endpoints/openapi/chat/completions"
            )
        )
        assertFalse(
            ZtAgentAiGoogleOAuthHelper.isValidVertexEndpoint(
                "https://aiplatform.googleapis.com/v1/projects/short/locations/global/endpoints/openapi/chat/completions"
            )
        )
    }

    @Test
    fun rejectsUntrustedHostsSchemesAndEndpointPaths() {
        assertFalse(
            ZtAgentAiGoogleOAuthHelper.isValidVertexEndpoint(
                "http://aiplatform.googleapis.com/v1/projects/my-project-123/locations/global/endpoints/openapi/chat/completions"
            )
        )
        assertFalse(
            ZtAgentAiGoogleOAuthHelper.isValidVertexEndpoint(
                "https://aiplatform.googleapis.com.attacker.example/v1/projects/my-project-123/locations/global/endpoints/openapi/chat/completions"
            )
        )
        assertFalse(
            ZtAgentAiGoogleOAuthHelper.isValidVertexEndpoint(
                "https://aiplatform.googleapis.com/v1/projects/my-project-123/locations/us-central1/endpoints/openapi/chat/completions"
            )
        )
        assertFalse(
            ZtAgentAiGoogleOAuthHelper.isValidVertexEndpoint(
                "https://aiplatform.googleapis.com/v1/projects/my-project-123/locations/global/endpoints/openapi/chat/completions?redirect=https://attacker.example"
            )
        )
    }
}

package app.githubble.mobile.network

import org.junit.Assert.*
import org.junit.Test

class NetworkEndpointPolicyTest {
    @Test fun onlyRemoteHttpsModelsAreAccepted() {
        for(value in listOf("http://api.example.com/v1", "http://localhost:8787/v1",
            "https://127.0.0.1/v1", "https://localhost./v1", "https://router.lan/v1",
            "https://10.12.0.4/v1", "https://192.168.0.2/v1", "https://[::1]/v1",
            "https://[fd00::1]/v1", "https://user:pass@example.com/v1",
            "https://example.com/v1?key=test", "https://example.com/v1#fragment")) {
            assertFalse(value, NetworkEndpointPolicy.isRemoteAddress(value))
        }
        assertTrue(NetworkEndpointPolicy.acceptsConfiguration("https://models.example.com:8443/v1","openai-chat"))
        assertTrue(NetworkEndpointPolicy.acceptsConfiguration("https://api.example.com/v1","openai-responses"))
        assertFalse(NetworkEndpointPolicy.acceptsConfiguration("https://api.example.com/v1","ollama"))
    }
}

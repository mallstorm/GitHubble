package app.githubble.mobile.network

import java.net.InetAddress
import java.net.UnknownHostException
import org.junit.Assert.*
import org.junit.Test

class DnsDiagnosticPolicyTest {
    @Test fun rejectsLoopbackAndLanWithoutOpeningSockets() {
        for (raw in listOf("127.0.0.1", "::1", "192.168.1.1", "169.254.169.254", "fc00::1")) {
            val answer = listOf(InetAddress.getByName("1.1.1.1"), InetAddress.getByName(raw))
            assertTrue(raw, runCatching { NetworkDnsPolicy.requirePublicDiagnosticAddresses(answer) }
                .exceptionOrNull() is UnknownHostException)
        }
    }
    @Test fun acceptsPublicDnsResultsAndNormalizesDomain() {
        val result = listOf(InetAddress.getByName("1.1.1.1"),InetAddress.getByName("2606:4700:4700::1111"))
        assertEquals(result,NetworkDnsPolicy.requirePublicDiagnosticAddresses(result))
        assertEquals("api.openai.com",NetworkDnsPolicy.publicDiagnosticHost(" API.OPENAI.COM. "))
        assertEquals("xn--e1afmkfd.xn--p1ai",NetworkDnsPolicy.publicDiagnosticHost("пример.рф"))
    }
    @Test fun rejectsLocalNamesUrlsAndExplicitPorts() {
        for (raw in listOf("", "https://example.com", "example.com:443", "test.local", "127.0.0.1", "example.com/path")) {
            assertTrue(raw,runCatching { NetworkDnsPolicy.publicDiagnosticHost(raw) }.isFailure)
        }
    }
}

package app.githubble.mobile.network

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Single routing/DNS boundary for API keys and every subscription transport. */
object AiNetwork {
    @JvmStatic fun initialize(context: Context) {
        NetworkDnsPolicy.initialize(context)
        RussianTrust.initialize(context)
        DnsRegistryManager.initialize(context)
        DnsRouteStore.initialize(context)
    }
    @JvmStatic fun client(): OkHttpClient = OkHttpClient.Builder()
        .dns(NetworkDnsPolicy.dns(publicOnly = true))
        .addInterceptor { chain -> NetworkEndpointPolicy.requireRemoteOrigin(chain.request().url); chain.proceed(chain.request()) }
        .addInterceptor(NetworkDnsPolicy.feedbackInterceptor())
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(15,TimeUnit.SECONDS).readTimeout(90,TimeUnit.SECONDS)
        .build()
    @JvmStatic fun open(url: String): HttpURLConnection {
        val parsed = url.toHttpUrlOrNull() ?: throw ApiFailure("Некорректный адрес API")
        NetworkEndpointPolicy.requireRemoteOrigin(parsed)
        return AiHttpConnection(URL(url))
    }
    @JvmStatic fun dnsSettings(): DnsSettings = NetworkDnsPolicy.current()
    @JvmStatic fun dnsProfiles(): DnsRegistrySnapshot = DnsRegistryManager.snapshot()
    @JvmStatic fun dnsRoutes(): DnsRoutingSnapshot = DnsHealthEngine.status.value
    @JvmStatic fun publishDnsRoutes() = DnsHealthEngine.publishSnapshot()
    @JvmStatic fun dnsProbe(host: String): DnsProbeResult {
        val hostname = NetworkDnsPolicy.publicDiagnosticHost(host)
        return validatedProbe(NetworkDnsPolicy.probe(hostname))
    }
    /** Tests the exact fixed resolver selected by Apply without writing settings. */
    @JvmStatic fun dnsProbeResolver(mode: String, endpoint: String, host: String): DnsProbeResult {
        val settings = NetworkDnsPolicy.normalize(mode,endpoint)
        require(settings.mode==NetworkDnsPolicy.MODE_DOH || settings.mode==NetworkDnsPolicy.MODE_DOT)
        val hostname = NetworkDnsPolicy.publicDiagnosticHost(host)
        return validatedProbe(NetworkDnsPolicy.probe(settings.mode,settings.endpoint,hostname))
    }
    private fun validatedProbe(result: DnsProbeResult): DnsProbeResult {
        if (!result.ok) return result
        val isPublic = result.addresses.all { address ->
            runCatching { NetworkDnsPolicy.isPublicAddress(java.net.InetAddress.getByName(address)) }.getOrDefault(false)
        }
        return if (isPublic) result else result.copy(ok=false, addresses=emptyList(), error="DNS вернул непубличный IP")
    }
    @JvmStatic fun sweepDns(service: String): Boolean = kotlinx.coroutines.runBlocking {
        try {
            kotlinx.coroutines.withTimeoutOrNull(45_000L) {
                DnsHealthEngine.runSweep(if (service.isBlank()) emptySet() else setOf(service))
                true
            } ?: false
        } finally { DnsHealthEngine.publishSnapshot() }
    }
    @JvmStatic fun updateDnsCatalog(url: String): DnsRegistrySnapshot =
        DnsRegistryManager.updateRemoteRegistry(url).also { DnsHealthEngine.publishSnapshot() }
    @JvmStatic fun upsertDns(id: String, name: String, mode: String, endpoint: String, domains: String, services: String) {
        DnsRegistryManager.upsertLocalProfile(id,name,mode,endpoint,domains,services)
    }
    @JvmStatic fun save(mode: String, endpoint: String) { NetworkDnsPolicy.save(mode,endpoint) }
    @JvmStatic fun removeDns(id: String) { DnsRegistryManager.removeLocalProfile(id) }
}

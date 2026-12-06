package app.githubble.mobile.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress

/** Only remote HTTPS services may receive model requests. OAuth loopback callbacks are not API endpoints. */
object NetworkEndpointPolicy {
    private val retired = setOf("ollama", "lmstudio", "vllm", "localai", "litellm", "oneapi", "newapi",
        "openwebui", "llamacpp", "sglang", "aphrodite", "xinference", "tgi", "jan", "msty",
        "koboldcpp", "tabbyapi", "textgenwebui", "openllm", "ray-serve", "triton-openai")
    private val wires = setOf("openai-chat", "openai-responses", "anthropic", "gemini")

    @JvmStatic fun allowedProvider(id: String): Boolean = id.lowercase() !in retired

    fun requireRemoteOrigin(url: HttpUrl) {
        val host = url.host.lowercase().trimEnd('.')
        val literal = ':' in host || host.all { it.isDigit() || it == '.' }
        val allowedHost = if (literal)
            runCatching { NetworkDnsPolicy.isPublicAddress(InetAddress.getByName(host)) }.getOrDefault(false)
        else '.' in host && !host.endsWith(".localhost") && !host.endsWith(".local") &&
            !host.endsWith(".internal") && !host.endsWith(".lan") && !host.endsWith(".home") && !host.endsWith(".arpa")
        if (url.scheme != "https" || !allowedHost || url.username.isNotEmpty() || url.password.isNotEmpty())
            throw ApiFailure("Поддерживается только удалённый HTTPS API без логина и пароля в URL")
    }

    fun requireApiUrl(url: HttpUrl) {
        requireRemoteOrigin(url)
        if (url.query != null || url.fragment != null)
            throw ApiFailure("Укажите базовый URL API без параметров и фрагмента")
    }

    @JvmStatic fun isRemoteAddress(raw: String): Boolean = runCatching {
        requireApiUrl(raw.toHttpUrlOrNull() ?: return false)
    }.isSuccess

    @JvmStatic fun acceptsConfiguration(base: String, protocol: String): Boolean =
        protocol in wires && isRemoteAddress(base)
}

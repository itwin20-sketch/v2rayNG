package com.v2ray.ang.handler

import java.net.IDN
import java.net.URI
import java.util.Locale

internal enum class ServiceCategory { Communication, Ai, Video, Custom }

internal data class InternetService(
    val id: String,
    val name: String,
    val url: String,
    val category: ServiceCategory,
)

internal object ServiceCatalog {
    val defaults = listOf(
        InternetService("telegram", "Telegram", "https://telegram.org/", ServiceCategory.Communication),
        InternetService("whatsapp", "WhatsApp", "https://www.whatsapp.com/", ServiceCategory.Communication),
        InternetService("instagram", "Instagram", "https://www.instagram.com/", ServiceCategory.Communication),
        InternetService("discord", "Discord", "https://discord.com/", ServiceCategory.Communication),
        InternetService("chatgpt", "ChatGPT", "https://chatgpt.com/", ServiceCategory.Ai),
        InternetService("gemini", "Gemini", "https://gemini.google.com/", ServiceCategory.Ai),
        InternetService("claude", "Claude", "https://claude.ai/", ServiceCategory.Ai),
        InternetService("youtube", "YouTube", "https://www.youtube.com/", ServiceCategory.Video),
    )

    private val authorityPattern = Regex("""([^@:]+)(?::443)?""")
    private val labelPattern = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
    private val localTlds = setOf("local", "localhost", "internal", "onion", "test", "invalid", "example", "lan")

    fun normalizeUrl(input: String): String? {
        val text = input.trim()
        if (text.isEmpty() || text.length > 512 || '\\' in text || text.any(Char::isISOControl)) return null
        val uri = runCatching { URI(if ("://" in text) text else "https://$text") }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawQuery != null || uri.rawFragment != null) return null
        val rawHost = uri.rawAuthority?.let { authorityPattern.matchEntire(it)?.groupValues?.get(1) } ?: return null
        val host = runCatching { IDN.toASCII(rawHost, IDN.USE_STD3_ASCII_RULES) }
            .getOrNull()?.lowercase(Locale.ROOT)?.removeSuffix(".") ?: return null
        val labels = host.split('.')
        if (host.length > 253 || labels.size < 2 || labels.any { !labelPattern.matches(it) }) return null
        val suffix = labels.last()
        if (suffix in localTlds || suffix.none(Char::isLetter)) return null
        return "https://$host" + uri.rawPath.orEmpty().ifEmpty { "/" }
    }
}

internal data class ServiceLayout(
    val order: List<String> = ServiceCatalog.defaults.map(InternetService::id),
    val hidden: Set<String> = emptySet(),
    val rows: Int = 2,
    val custom: List<InternetService> = emptyList(),
) {
    val all: List<InternetService>
        get() {
            val byId = (ServiceCatalog.defaults + custom).associateBy(InternetService::id)
            return order.mapNotNull(byId::get)
        }

    val visible: List<InternetService> get() = all.filterNot { it.id in hidden }

    fun move(id: String, destination: String): ServiceLayout {
        val from = order.indexOf(id)
        val to = order.indexOf(destination)
        if (from < 0 || to < 0 || from == to) return this
        return copy(order = order.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun toggleHidden(id: String): ServiceLayout = copy(hidden = if (id in hidden) hidden - id else hidden + id)

    fun reset(): ServiceLayout = ServiceLayout(
        order = ServiceCatalog.defaults.map(InternetService::id) + custom.map(InternetService::id),
        custom = custom,
    )

    fun normalized(): ServiceLayout {
        val known = (ServiceCatalog.defaults + custom).map(InternetService::id)
        return copy(order = (order.filter { it in known } + known).distinct(), hidden = hidden.intersect(known.toSet()),
            rows = if (rows == 1) 1 else 2)
    }
}

internal enum class ServiceAvailability { Available, Unstable, Unavailable }
internal enum class ServiceIssue { Redirect, AccessDenied, RateLimited, Http, Slow, Dns, DnsResolver, Tls, Proxy, Timeout, Transport, Tcp }

internal data class ServiceCheckResult(
    val availability: ServiceAvailability,
    val checkedAtMillis: Long,
    val latencyMillis: Long? = null,
    val issue: ServiceIssue? = null,
    val code: Int? = null,
) : java.io.Serializable {
    companion object {
        fun http(code: Int, elapsedMillis: Long, now: Long): ServiceCheckResult {
            val issue = when (code) {
                in 200..299 -> if (elapsedMillis >= 2500) ServiceIssue.Slow else null
                in 300..399 -> ServiceIssue.Redirect
                401, 403, 451 -> ServiceIssue.AccessDenied
                429 -> ServiceIssue.RateLimited
                else -> ServiceIssue.Http
            }
            val availability = when (issue) {
                null -> ServiceAvailability.Available
                ServiceIssue.Http -> ServiceAvailability.Unavailable
                else -> ServiceAvailability.Unstable
            }
            return ServiceCheckResult(availability, now, elapsedMillis, issue, code)
        }
    }
}

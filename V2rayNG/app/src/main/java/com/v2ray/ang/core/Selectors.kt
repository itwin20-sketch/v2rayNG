package com.v2ray.ang.core

import android.net.VpnService
import android.os.Build
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.util.JsonUtil

internal object Selectors {
    private const val KEY = "relay_domain_selectors_v1"
    private val host = Regex("""(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}""")

    fun domains(input: String): List<String>? {
        val names = input.lowercase().split(Regex("[,\\s]+")).filter(String::isNotBlank).distinct()
        return names.takeIf { it.size in 1..128 && it.all { name -> name.length <= 253 && host.matches(name) } }
    }

    private fun preset(id: String, names: String) = RulesetItem(
        id = id, remarks = id, domain = requireNotNull(domains(names)), enabled = false
    )

    fun load(): List<RulesetItem> {
        val raw = MmkvManager.decodeSettingsString(KEY)
        if (raw != null) return requireNotNull(JsonUtil.fromJson(raw, Array<RulesetItem>::class.java)).toList()
        return listOf(
            preset("YouTube", "youtube.com youtu.be googlevideo.com ytimg.com youtube-nocookie.com youtubei.googleapis.com"),
            preset("AI", "chatgpt.com openai.com oaistatic.com oaiusercontent.com claude.ai anthropic.com gemini.google.com"),
            preset("Telegram", "telegram.org telegram.me t.me telegram-cdn.org"),
            preset("Social", "instagram.com cdninstagram.com facebook.com fbcdn.net x.com twitter.com twimg.com vk.com")
        )
    }

    fun save(items: List<RulesetItem>) = MmkvManager.encodeSettings(KEY, JsonUtil.toJson(items))

    fun overlaps(a: List<String>, b: List<String>) = a.any { x ->
        b.any { y -> x == y || x.endsWith(".$y") || y.endsWith(".$x") }
    }

    fun install(service: VpnService, config: V2rayConfig) {
        val groups = load().filter { it.enabled }
        if (groups.isEmpty() || MmkvManager.decodeSettingsBool(AppConfig.PREF_SNIFFING_ENABLED, true) == false) return
        val allowDirect = Build.VERSION.SDK_INT >= 29 && runCatching {
            !service.isLockdownEnabled && !ConnectionProfilesStorage.decode(
                MmkvManager.decodeSettingsString(AppConfig.PREF_CONNECTION_PROFILES)
            ).requireLockdown
        }.getOrDefault(false)
        val ids = groups.map { it.outboundTag }.distinct() - AppConfig.TAG_DIRECT
        val profiles = if (ids.isEmpty()) emptyMap() else MmkvManager.readCatalogIndex("", ids)
        val targets = mutableMapOf<String, String>()
        val routes = groups.map { group ->
            val tag = targets.getOrPut(group.outboundTag) {
                target(group.outboundTag, allowDirect) { guid ->
                    val profile = profiles[guid]?.takeIf(::supportsStrictChainHop) ?: return@target null
                    val outbound = runCatching { CoreOutboundBuilder.convert(profile) }.getOrNull() ?: return@target null
                    val tag = "relay-selector-$guid"
                    require(config.outbounds.none { it.tag == tag })
                    outbound.tag = tag
                    config.outbounds.add(outbound)
                    tag
                }
            }
            require(config.outbounds.any { it.tag == tag })
            rule(group, tag)
        }
        // Keep explicit security rules and everything preceding them in its original order.
        val rules = config.routing.rules
        rules.addAll(rules.indexOfLast { it.outboundTag == AppConfig.TAG_BLOCKED } + 1, routes)
    }

    internal fun target(id: String, direct: Boolean, resolve: (String) -> String?): String =
        when (id) {
            AppConfig.TAG_DIRECT -> if (direct) id else AppConfig.TAG_BLOCKED
            "" -> AppConfig.TAG_BLOCKED
            else -> resolve(id) ?: AppConfig.TAG_BLOCKED
        }

    internal fun rule(group: RulesetItem, tag: String): V2rayConfig.RoutingBean.RulesBean {
        val names = requireNotNull(group.domain)
        require(domains(names.joinToString(" ")) == names)
        return V2rayConfig.RoutingBean.RulesBean(
            inboundTag = listOf("socks", "tun"), port = "1-52,54-65535",
            domain = names.map { "domain:$it" }, outboundTag = tag
        )
    }
}

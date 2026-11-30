package com.v2ray.ang.handler

import com.google.gson.annotations.SerializedName
import com.v2ray.ang.R
import com.v2ray.ang.util.JsonUtil

internal data class SmartAppPreset(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String = "",
    @SerializedName("packages") val packages: Set<String> = emptySet(),
)

internal object SmartAppPresets {
    private const val SETTINGS_KEY = "relay_smart_app_presets_v1"

    val titles = mapOf(
        "messengers" to R.string.relay_apps_messengers,
        "social" to R.string.relay_apps_social,
        "ai" to R.string.relay_apps_ai,
        "media" to R.string.relay_apps_media,
        "mine" to R.string.relay_apps_mine,
    )

    val defaults = listOf(
        SmartAppPreset("messengers", packages = setOf(
            "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram", "com.whatsapp", "com.whatsapp.w4b",
            "com.discord", "org.thoughtcrime.securesms", "com.viber.voip",
        )),
        SmartAppPreset("social", packages = setOf(
            "com.instagram.android", "com.instagram.lite", "com.facebook.katana", "com.facebook.lite",
            "com.twitter.android", "com.linkedin.android", "com.snapchat.android", "xyz.blueskyweb.app",
        )),
        SmartAppPreset("ai", packages = setOf("com.openai.chatgpt", "com.google.android.apps.bard", "com.anthropic.claude")),
        SmartAppPreset("media", packages = setOf(
            "com.google.android.youtube", "com.google.android.apps.youtube.music", "com.spotify.music", "com.netflix.mediaclient",
        )),
        SmartAppPreset("mine"),
    )

    private data class Snapshot(@SerializedName("presets") val presets: List<SmartAppPreset>)

    fun load(): List<SmartAppPreset> {
        val saved = MmkvManager.decodeSettingsString(SETTINGS_KEY)
            ?.let { JsonUtil.fromJsonSafe(it, Snapshot::class.java)?.presets }.orEmpty()
        val overrides = saved.associateBy(SmartAppPreset::id)
        val standardIds = titles.keys
        return defaults.map { overrides[it.id] ?: it } + saved.filter { it.id !in standardIds }
    }

    fun save(presets: List<SmartAppPreset>): Boolean =
        MmkvManager.encodeSettings(SETTINGS_KEY, JsonUtil.toJson(Snapshot(presets)))

    fun installed(presets: List<SmartAppPreset>, ids: Set<String>, installed: Set<String>): Set<String> =
        presets.asSequence().filter { it.id in ids }.flatMap { it.packages.asSequence() }
            .filter { it in installed }.toSet()

    fun mergeSelection(previous: Set<String>, matched: Set<String>): Set<String> = previous + matched
}

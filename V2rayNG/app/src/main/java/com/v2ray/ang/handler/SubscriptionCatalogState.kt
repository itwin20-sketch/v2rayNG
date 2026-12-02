package com.v2ray.ang.handler

import com.v2ray.ang.util.JsonUtil

internal data class SubscriptionCatalogState(
    val server: String? = null,
    val mode: String? = null,
    val region: String? = null,
    val favorites: Boolean = false,
    val firstServer: String? = null,
    val index: Int = 0,
    val offset: Int = 0,
) {
    fun position(visible: List<String>): Int {
        if (visible.isEmpty()) return 0
        val anchor = firstServer?.let(visible::indexOf) ?: -1
        return if (anchor >= 0) anchor else index.coerceIn(0, visible.lastIndex)
    }

    companion object {
        private fun key(id: String) = "relay_catalog_state:$id"

        fun read(id: String): SubscriptionCatalogState =
            MmkvManager.decodeSettingsString(key(id))?.let { JsonUtil.fromJsonSafe(it, SubscriptionCatalogState::class.java) }
                ?: SubscriptionCatalogState()

        fun remove(id: String) = MmkvManager.encodeSettings(key(id), null as String?)

        fun save(id: String, state: SubscriptionCatalogState) =
            MmkvManager.encodeSettings(key(id), JsonUtil.toJson(state))
    }
}

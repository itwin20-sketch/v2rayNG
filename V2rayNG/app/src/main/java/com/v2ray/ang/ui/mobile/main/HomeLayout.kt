package com.v2ray.ang.ui.mobile.main

import androidx.annotation.StringRes
import com.v2ray.ang.R

internal enum class HomeBlock(val id: String, @StringRes val label: Int) {
    Profiles("profiles", R.string.glass_home_profiles),
    Server("server", R.string.glass_servers),
    ExternalIp("external-ip", R.string.glass_home_external_ip),
    Regions("regions", R.string.glass_home_regions),
    Traffic("traffic", R.string.glass_traffic_title),
    Chart("chart", R.string.glass_home_chart),
    Services("services", R.string.glass_services),
    Diagnostics("diagnostics", R.string.glass_home_diagnostics),
}

internal data class HomeLayout(
    val order: List<HomeBlock> = HomeBlock.entries,
    val hidden: Set<HomeBlock> = emptySet(),
    val compact: Boolean = true,
) {
    fun move(fromId: String, toId: String): HomeLayout {
        val source = order.indexOfFirst { it.id == fromId }
        val target = order.indexOfFirst { it.id == toId }
        if (source < 0 || target < 0 || source == target) return this
        val reordered = order.toMutableList()
        reordered.add(target, reordered.removeAt(source))
        return copy(order = reordered)
    }

    fun encode(): String =
        listOf("1", if (compact) "1" else "0", order.joinToString(",") { it.id }, hidden.joinToString(",") { it.id })
            .joinToString("|")

    companion object {
        fun decode(raw: String?): HomeLayout {
            val parts = raw.orEmpty().split("|")
            if (parts.size != 4 || parts[0] != "1") return HomeLayout()
            val byId = HomeBlock.entries.associateBy { it.id }
            val order = parts[2].split(",").mapNotNull(byId::get).distinct()
            return HomeLayout(
                order = order + HomeBlock.entries.filterNot(order::contains),
                hidden = parts[3].split(",").mapNotNull(byId::get).toSet(),
                compact = parts[1] != "0",
            )
        }
    }
}

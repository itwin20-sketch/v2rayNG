package com.v2ray.ang.ui.mobile.main

import java.util.Locale

/** Country assignments and connection rules belong to the server picker, not the tunnel. */
internal enum class ServerRegion(val id: String, countryCodes: String) {
    Europe("europe", "AD AL AT AX BA BE BG BY CH CY CZ DE DK EE ES FI FO FR GB GG GI GR HR HU IE IM IS IT JE LI LT LU LV MC MD ME MK MT NL NO PL PT RO RS RU SE SI SJ SK SM UA VA"),
    Asia("asia", "AF AM AZ BD BT CN GE HK ID IN JP KG KH KP KR KZ LA LK MM MN MO MV MY NP PH PK SG TH TJ TL TM TW UZ VN"),
    NorthAmerica("north-america", "AG AI AW BB BL BM BQ BS BZ CA CR CU CW DM DO GD GL GP GT HN HT JM KN KY LC MF MQ MS MX NI PA PM PR SV SX TC TT US VC VG VI"),
    SouthAmerica("south-america", "AR BO BR CL CO EC FK GF GY PE PY SR UY VE"),
    Africa("africa", "AO BF BI BJ BW CD CF CG CI CM CV DJ DZ EG EH ER ET GA GH GM GN GQ GW KE KM LR LS LY MA MG ML MR MU MW MZ NA NE NG RE RW SC SD SH SL SN SO SS ST SZ TD TG TN TZ UG YT ZA ZM ZW"),
    MiddleEast("middle-east", "AE BH IL IQ IR JO KW LB OM PS QA SA SY TR YE"),
    Oceania("oceania", "AS AU CK FJ FM GU KI MH MP NC NF NR NU NZ PF PG PN PW SB TK TO TV UM VU WF WS");

    private val codes = countryCodes.split(' ').toSet()

    companion object {
        private val byCountry = entries.flatMap { region -> region.codes.map { it to region } }.toMap()
        fun forCountry(country: String?): ServerRegion? = byCountry[country]
    }
}

internal val serverCountryCodes: Set<String> = Locale.getISOCountries().toSet()

internal fun countryFromProfileFlag(label: String): String? {
    var offset = 0
    while (offset < label.length) {
        val first = label.codePointAt(offset)
        offset += Character.charCount(first)
        if (first !in 0x1F1E6..0x1F1FF || offset == label.length) continue
        val second = label.codePointAt(offset)
        if (second !in 0x1F1E6..0x1F1FF) continue
        val code = "${'A' + (first - 0x1F1E6)}${'A' + (second - 0x1F1E6)}"
        if (code in serverCountryCodes) return code
        offset += Character.charCount(second)
    }
    return null
}

internal fun serverCountryFlag(code: String): String =
    code.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")

internal data class ServerCandidate(
    val guid: String,
    val name: String,
    val protocol: String,
    val delay: Long,
    val country: String?,
    val countryName: String = "",
) {
    val region: ServerRegion? get() = ServerRegion.forCountry(country)
}

internal data class ServerBrowserPolicy(
    val favorites: List<String> = emptyList(),
    val pinned: Set<String> = emptySet(),
    val countries: Map<String, String> = emptyMap(),
    val excludedCountries: Set<String> = emptySet(),
    val excludedRegions: Set<ServerRegion> = emptySet(),
    val priorities: List<ServerRegion> = ServerRegion.entries,
    val sortByDelay: Boolean = false,
    val hideUnavailable: Boolean = false,
    val compact: Boolean = true,
) {
    fun toggleFavorite(guid: String): ServerBrowserPolicy =
        if (guid in favorites) copy(favorites = favorites - guid, pinned = pinned - guid)
        else copy(favorites = favorites + guid)

    fun togglePin(guid: String): ServerBrowserPolicy {
        if (guid in pinned) return copy(pinned = pinned - guid)
        return copy(favorites = if (guid in favorites) favorites else favorites + guid, pinned = pinned + guid)
    }

    fun moveFavorite(guid: String, target: String): ServerBrowserPolicy {
        if ((guid in pinned) != (target in pinned)) return this
        val from = favorites.indexOf(guid)
        val to = favorites.indexOf(target)
        if (from < 0 || to < 0 || from == to) return this
        return copy(favorites = favorites.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun filtered(
        candidates: List<ServerCandidate>,
        favoritesOnly: Boolean,
        region: ServerRegion?,
        query: String,
    ): List<ServerCandidate> {
        val favoriteOrder = if (favoritesOnly) favorites.withIndex().associate { it.value to it.index } else emptyMap()
        val terms = query.lowercase(Locale.ROOT).trim().split(' ').filter(String::isNotBlank)
        val matched = candidates.filter {
            (!favoritesOnly || it.guid in favoriteOrder) &&
                (region == null || it.region == region) &&
                (!hideUnavailable || it.delay >= 0) &&
                (terms.isEmpty() || terms.all { term ->
                    it.name.contains(term, ignoreCase = true) ||
                        it.protocol.contains(term, ignoreCase = true) ||
                        it.country?.equals(term, ignoreCase = true) == true ||
                        it.countryName.contains(term, ignoreCase = true)
                })
        }
        val byDelay = compareBy<ServerCandidate> {
            when {
                it.delay > 0 -> 0
                it.delay == 0L -> 1
                else -> 2
            }
        }.thenBy { if (it.delay > 0) it.delay else 0 }
        return when {
            favoritesOnly -> {
                val byPin = compareBy<ServerCandidate> { it.guid !in pinned }
                val byPinAndDelay = if (sortByDelay) byPin.then(byDelay) else byPin
                matched.sortedWith(byPinAndDelay.thenBy { favoriteOrder.getValue(it.guid) })
            }
            sortByDelay -> matched.sortedWith(byDelay)
            else -> matched
        }
    }

    fun best(candidates: List<ServerCandidate>, region: ServerRegion?): ServerCandidate? {
        val priority = priorities.withIndex().associate { it.value to it.index }
        return candidates.asSequence().filter {
            val classified = it.region
            it.delay > 0 && classified != null && classified !in excludedRegions &&
                it.country !in excludedCountries && (region == null || region == classified)
        }.minWithOrNull(compareBy<ServerCandidate> { priority[it.region] ?: Int.MAX_VALUE }
            .thenBy { it.delay }.thenBy { it.guid })
    }

    fun encode(): String =
        listOf(
            "1",
            favorites.joinToString(","),
            pinned.joinToString(","),
            countries.entries.joinToString(",") { "${it.key}:${it.value}" },
            excludedCountries.joinToString(","),
            excludedRegions.joinToString(",") { it.id },
            priorities.joinToString(",") { it.id },
            if (sortByDelay) "1" else "0",
            if (hideUnavailable) "1" else "0",
            if (compact) "1" else "0",
        ).joinToString("|")

    companion object {
        fun decode(stored: String?, legacyFavorites: Set<String> = emptySet()): ServerBrowserPolicy {
            val values = stored.orEmpty().split('|')
            if (values.size != 10 || values[0] != "1") return ServerBrowserPolicy(favorites = legacyFavorites.sorted())
            fun list(index: Int) = values[index].split(',').filter(String::isNotEmpty).distinct()
            fun regions(index: Int) = list(index).mapNotNull { id -> ServerRegion.entries.find { it.id == id } }
            val favorites = list(1)
            val priority = regions(6)
            val countries = list(3).mapNotNull { entry ->
                val separator = entry.lastIndexOf(':')
                val country = entry.substringAfterLast(':')
                if (separator > 0 && country in serverCountryCodes) entry.substring(0, separator) to country else null
            }.toMap()
            return ServerBrowserPolicy(
                favorites = favorites,
                pinned = list(2).toSet().intersect(favorites.toSet()),
                countries = countries,
                excludedCountries = list(4).filterTo(mutableSetOf()) { it in serverCountryCodes },
                excludedRegions = regions(5).toSet(),
                priorities = priority + ServerRegion.entries.filterNot(priority::contains),
                sortByDelay = values[7] == "1",
                hideUnavailable = values[8] == "1",
                compact = values[9] != "0",
            )
        }
    }
}

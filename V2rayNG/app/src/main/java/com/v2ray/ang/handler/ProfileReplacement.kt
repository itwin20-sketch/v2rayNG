package com.v2ray.ang.handler

import com.google.gson.JsonParser
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.extension.isGroupType

internal object ProfileReplacement {
    internal fun prependNewProfiles(existing: List<String>, incoming: Collection<String>): List<String> {
        val indexed = existing.toHashSet()
        val added = incoming.filter(indexed::add)
        return added.asReversed() + existing
    }

    fun sameRawPayload(previous: String?, incoming: String?, ignoreRemarks: Boolean = false): Boolean {
        if (previous == incoming) return true
        if (previous == null || incoming == null) return false
        if (!previous.trimStart().startsWith('{') || !incoming.trimStart().startsWith('{')) return false
        return runCatching {
            val old = JsonParser.parseString(previous).asJsonObject
            val fresh = JsonParser.parseString(incoming).asJsonObject
            if (ignoreRemarks) {
                old.remove("remarks")
                fresh.remove("remarks")
            }
            old == fresh
        }.getOrDefault(false)
    }


    /** Match unchanged payloads one to one so their GUIDs and measurements can survive a refresh. */
    fun unchangedProfileIds(
        previous: Map<String, ProfileItem?>,
        incoming: Map<String, ProfileItem>,
        rawMatches: (String, String) -> Boolean,
    ): Map<String, String> {
        val oldByPayload = mutableMapOf<ProfileItem, MutableList<String>>()
        previous.forEach { (guid, profile) ->
            if (profile != null && !profile.configType.isGroupType()) {
                oldByPayload.getOrPut(profile.copy(addedTime = 0)) { mutableListOf() }.add(guid)
            }
        }
        val matchesByIncoming = mutableMapOf<String, String>()
        incoming.forEach { (guid, profile) ->
            val matches = oldByPayload[profile.copy(addedTime = 0)]
            val match = matches?.firstOrNull { rawMatches(it, guid) }
            if (match != null) {
                matchesByIncoming[guid] = match
                matches.remove(match)
            }
        }
        if (previous.isEmpty() || matchesByIncoming.size == incoming.size) return matchesByIncoming

        // Require uniqueness across the whole subscription, including profiles matched by name.
        val oldByConnection = previous.entries.filter { it.value?.configType?.isGroupType() == false }
            .groupBy { it.value?.copy(addedTime = 0, remarks = "") }
        val incomingByConnection = incoming.entries.groupBy { it.value.copy(addedTime = 0, remarks = "") }
        for ((connection, candidates) in incomingByConnection) {
            val fresh = candidates.singleOrNull() ?: continue
            if (fresh.key in matchesByIncoming) continue
            val old = oldByConnection[connection]?.singleOrNull() ?: continue
            if (old.value?.remarks != fresh.value.remarks && rawMatches(old.key, fresh.key)) {
                matchesByIncoming[fresh.key] = old.key
            }
        }
        return matchesByIncoming
    }

    /**
     * Finds the profile that should become selected after publishing a replacement batch.
     * The first profile becomes selected when the store has no current selection.
     */
    fun findSelectedReplacement(
        profiles: Map<String, ProfileItem>,
        currentSelection: String?,
        selectedProfile: ProfileItem?,
    ): String? {
        if (profiles.isEmpty()) return null
        if (currentSelection.isNullOrBlank()) return profiles.keys.first()
        if (selectedProfile == null) return null

        if (selectedProfile.remarks.isNotBlank()) {
            profiles.entries.firstOrNull { (_, candidate) ->
                isSameText(candidate.remarks, selectedProfile.remarks) &&
                        isSameText(candidate.server, selectedProfile.server) &&
                        isSameText(candidate.serverPort, selectedProfile.serverPort) &&
                        isSameText(candidate.password, selectedProfile.password)
            }?.key?.let { return it }

            profiles.entries.firstOrNull { (_, candidate) ->
                isSameText(candidate.remarks, selectedProfile.remarks)
            }?.key?.let { return it }
        }

        profiles.entries.firstOrNull { (_, candidate) ->
            isSameText(candidate.server, selectedProfile.server) &&
                    isSameText(candidate.serverPort, selectedProfile.serverPort) &&
                    isSameText(candidate.password, selectedProfile.password)
        }?.key?.let { return it }

        profiles.entries.firstOrNull { (_, candidate) ->
            isSameText(candidate.server, selectedProfile.server) &&
                    isSameText(candidate.serverPort, selectedProfile.serverPort)
        }?.key?.let { return it }

        profiles.entries.firstOrNull { (_, candidate) ->
            isSameText(candidate.server, selectedProfile.server)
        }?.key?.let { return it }

        return profiles.keys.firstOrNull()
    }

    /**
     * Finds replaced payloads that are safe to remove.
     *
     * A null cross-group reference set means that at least one raw group index could not
     * be read. In that case deletion fails closed.
     */
    fun findRemovablePayloads(
        replacedServers: Collection<String>,
        replacementServers: Set<String>,
        protectedServer: String?,
        serversReferencedByOtherGroups: Set<String>?,
    ): Set<String> {
        if (serversReferencedByOtherGroups == null) return emptySet()

        return replacedServers.filterTo(linkedSetOf()) { guid ->
            guid != protectedServer &&
                    guid !in replacementServers &&
                    guid !in serversReferencedByOtherGroups
        }
    }

    /**
     * Finds the replaced group profiles that stay in the replaced group index.
     *
     * Groups are kept so that groups created by hand survive a subscription update. A group
     * that the batch imports again (same type and remarks) is dropped: share links such as
     * v2rayn:// create it with a new GUID on every update, so keeping it would add a copy.
     */
    fun findKeptGroups(
        replacedProfiles: Map<String, ProfileItem?>,
        profiles: Collection<ProfileItem>,
    ): List<String> {
        val importedGroups = profiles
            .filter { it.configType.isGroupType() }
            .mapTo(hashSetOf()) { it.configType to it.remarks }

        return replacedProfiles.filter { (_, profile) ->
            profile != null &&
                    profile.configType.isGroupType() &&
                    (profile.configType to profile.remarks) !in importedGroups
        }.keys.toList()
    }

    private fun isSameText(left: String?, right: String?): Boolean {
        if (left.isNullOrBlank() || right.isNullOrBlank()) return false
        return left.trim().equals(right.trim(), ignoreCase = true)
    }
}

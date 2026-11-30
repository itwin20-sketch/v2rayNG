package com.v2ray.ang.ui.main

import com.v2ray.ang.ui.mobile.main.ConnectionProfiles
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.ProfileNetworkAction
import com.v2ray.ang.ui.mobile.main.profileNetworkAction
import com.v2ray.ang.ui.mobile.main.catalogProfileRules
import com.v2ray.ang.ui.mobile.main.ProfileRules
import com.v2ray.ang.ui.mobile.main.ProfileServer
import com.v2ray.ang.ui.mobile.main.ServerRegion
import com.v2ray.ang.ui.mobile.main.TrustedWifiAction
import com.v2ray.ang.ui.mobile.main.profileMeasurementNetwork
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConnectionProfilesTest {
    @Test
    fun trustedWifiRenamePreservesRuleAndUnreadableSsidDoesNotMatch() {
        val settings = ConnectionProfiles(mode = ProfileMode.Mobile, wifi = ProfileRules(autoConnect = true),
            mobile = ProfileRules(autoConnect = true), trustedEnabled = true, trustedWifi = setOf("Home", "Guest", "Work"),
            trustedActions = mapOf("Home" to TrustedWifiAction.WifiProfile, "Guest" to TrustedWifiAction.Keep))
        val renamed = settings.renameTrustedWifi("Home", "New home")
        val restored = ConnectionProfilesStorage.decode(ConnectionProfilesStorage.encode(renamed))
        assertNull(restored.trustedAction(ProfileNetwork.Wifi, null))
        assertNull(restored.trustedAction(ProfileNetwork.Wifi, "Home"))
        assertEquals(ProfileMode.Wifi, restored.effectiveProfile(ProfileNetwork.Wifi, "New home"))
        assertEquals(TrustedWifiAction.Keep, restored.trustedAction(ProfileNetwork.Wifi, "Guest"))
        assertFalse(restored.canAutoConnect(ProfileMode.Mobile, ProfileNetwork.Wifi, "Work"))
        assertNull(restored.trustedAction(ProfileNetwork.Mobile, "New home"))
        assertNull(ConnectionProfilesStorage.normalizedSsid("<UNKNOWN SSID>"))
        assertEquals(restored, restored.renameTrustedWifi("New home", "Guest"))
    }

    @Test
    fun pingNetworkComesFromTheExplicitProfileWhenReadingMeasurements() {
        assertEquals(ProfileNetwork.Wifi, profileMeasurementNetwork(ProfileMode.Wifi))
        assertEquals(ProfileNetwork.Mobile, profileMeasurementNetwork(ProfileMode.Mobile))
        assertNull(profileMeasurementNetwork(ProfileMode.Auto))
    }

    @Test
    fun autoUsesPhysicalTransportAndPinnedModeUsesItsOwnRules() {
        val settings = ConnectionProfiles(wifi = ProfileRules(primary = "wifi"), mobile = ProfileRules(primary = "lte"))
        assertEquals(ProfileMode.Wifi, settings.profile(ProfileNetwork.Wifi))
        assertEquals(ProfileMode.Mobile, settings.profile(ProfileNetwork.Mobile))
        assertNull(settings.profile(ProfileNetwork.Offline))
        assertNull(settings.profile(ProfileNetwork.Other))
        val pinned = settings.copy(mode = ProfileMode.Mobile)
        assertEquals(ProfileMode.Mobile, pinned.profile(ProfileNetwork.Wifi))
        assertNull(pinned.profile(ProfileNetwork.Offline))
        assertEquals("wifi", settings.rules(ProfileMode.Wifi).primary)
        assertEquals("lte", settings.rules(ProfileMode.Mobile).primary)
    }

    @Test
    fun catalogFilterUsesPhysicalNetworkIndependentlyOfTheActiveVpnMode() {
        val wifi = ProfileRules(primary = "wifi", excludedCountries = setOf("US"))
        val mobile = ProfileRules(primary = "lte", excludedRegions = setOf(ServerRegion.Europe))
        val settings = ConnectionProfiles(mode = ProfileMode.Mobile, wifi = wifi, mobile = mobile)

        assertEquals(wifi, catalogProfileRules(settings, ProfileNetwork.Wifi, ProfileMode.Auto))
        assertEquals(mobile, catalogProfileRules(settings, ProfileNetwork.Mobile, ProfileMode.Auto))
        assertEquals(wifi, catalogProfileRules(settings, ProfileNetwork.Mobile, ProfileMode.Wifi))
        assertEquals(mobile, catalogProfileRules(settings, ProfileNetwork.Wifi, ProfileMode.Mobile))
        assertNull(catalogProfileRules(settings, ProfileNetwork.Offline, ProfileMode.Auto))
        assertNull(catalogProfileRules(ConnectionProfiles(), ProfileNetwork.Wifi, ProfileMode.Auto))
        assertNull(catalogProfileRules(ConnectionProfiles(), ProfileNetwork.Mobile, ProfileMode.Mobile))
        assertNull(catalogProfileRules(null, ProfileNetwork.Wifi, ProfileMode.Wifi))
        assertEquals(ProfileMode.Mobile, settings.profile(ProfileNetwork.Wifi))
    }

    @Test
    fun unassignedCatalogModeStillHonorsExplicitCountryRules() {
        val rules = ProfileRules(excludedCountries = setOf("DE"), excludedRegions = setOf(ServerRegion.Asia))
        val settings = ConnectionProfiles(wifi = rules)
        assertEquals(rules, catalogProfileRules(settings, ProfileNetwork.Wifi, ProfileMode.Auto))
        assertEquals(rules, catalogProfileRules(settings, ProfileNetwork.Offline, ProfileMode.Wifi))
        assertFalse(rules.allowsCountry("DE"))
        assertFalse(rules.allowsCountry("JP"))
        assertFalse(rules.allowsCountry(null))
        assertTrue(rules.allowsCountry("FR"))
    }

    @Test
    fun filteredCandidatesPreserveFailoverOrderAndRejectUnknownCountriesWithRestrictions() {
        val candidates = listOf(
            ProfileServer("private", "Unclassified", null),
            ProfileServer("europe", "Berlin", "DE"),
            ProfileServer("usa", "New York", "US"),
            ProfileServer("sg", "Singapore", "SG"),
            ProfileServer("jp", "Tokyo", "JP"),
        ).associateBy { it.guid }
        val wifi = ProfileRules("europe", listOf("private", "usa", "sg", "jp", "sg", "removed"),
            excludedRegions = setOf(ServerRegion.Europe), excludedCountries = setOf("US"))
        assertEquals(listOf("sg", "jp"), wifi.candidates(candidates).map { it.guid })
        assertEquals(listOf("jp"), wifi.copy(keepCountry = true, lastCountry = "JP").candidates(candidates).map { it.guid })
        assertTrue(wifi.copy(keepCountry = true, lastCountry = "DE").candidates(candidates).isEmpty())
        assertEquals("private", ProfileRules("private").candidates(candidates).single().guid)
    }

    @Test
    fun trustedNamesDisableOnlyAutomaticConnectionOnWifi() {
        val settings = ConnectionProfiles(wifi = ProfileRules(autoConnect = true), mobile = ProfileRules(autoConnect = true),
            trustedWifi = setOf("Private Home"))
        assertFalse(settings.canAutoConnect(ProfileMode.Wifi, ProfileNetwork.Wifi, "Private Home"))
        assertFalse(settings.canAutoConnect(ProfileMode.Mobile, ProfileNetwork.Wifi, "Private Home"))
        assertTrue(settings.canAutoConnect(ProfileMode.Wifi, ProfileNetwork.Wifi, null))
        assertTrue(settings.canAutoConnect(ProfileMode.Mobile, ProfileNetwork.Mobile, "Private Home"))
        assertFalse(ConnectionProfiles().canAutoConnect(ProfileMode.Mobile, ProfileNetwork.Mobile, null))
    }

    @Test
    fun liveSwitchRequiresSystemProtectionEvenWhenAutoconnectIsEnabled() {
        assertEquals(ProfileNetworkAction.RequireProtection, profileNetworkAction(true, null, true, true, false))
        assertEquals(ProfileNetworkAction.RequireProtection, profileNetworkAction(true, false, false, true, false))
        assertEquals(ProfileNetworkAction.ProtectedSwitch, profileNetworkAction(true, true, false, true, false))
        assertEquals(ProfileNetworkAction.Hold, profileNetworkAction(false, null, false, true, false))
        assertEquals(ProfileNetworkAction.Hold, profileNetworkAction(false, null, true, true, true))
        assertEquals(ProfileNetworkAction.Connect, profileNetworkAction(false, null, true, true, false))
    }

    @Test
    fun roundTripKeepsBothProfilesAndRememberedCountriesIndependent() {
        val settings = ConnectionProfiles(
            mode = ProfileMode.Wifi,
            wifi = ProfileRules("a", listOf("b"), excludedRegions = setOf(ServerRegion.Asia),
                keepCountry = true, lastCountry = "DE", autoConnect = true),
            mobile = ProfileRules("mobile", listOf("backup"), excludedCountries = setOf("US")),
            trustedWifi = setOf("Guest Wifi"),
        )
        assertEquals(settings, ConnectionProfilesStorage.decode(ConnectionProfilesStorage.encode(settings)))
        assertEquals(ConnectionProfiles(), ConnectionProfilesStorage.decode(null))
        assertEquals(ConnectionProfiles(), ConnectionProfilesStorage.decode("{\"version\":2}"))
    }

    @Test
    fun rejectsInvalidAndRedactedWifiNames() {
        assertEquals("Home", ConnectionProfilesStorage.normalizedSsid("\"Home\""))
        assertNull(ConnectionProfilesStorage.normalizedSsid("<unknown ssid>"))
        assertNull(ConnectionProfilesStorage.normalizedSsid("a".repeat(33)))
        assertNull(ConnectionProfilesStorage.normalizedSsid("Name\u0000"))
    }
}

package com.v2ray.ang.ui.main

import com.v2ray.ang.ui.mobile.main.ConnectionProfiles
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileRules
import com.v2ray.ang.ui.mobile.main.SmartOptions
import com.v2ray.ang.ui.mobile.main.mergeProfileEditor
import com.v2ray.ang.ui.mobile.main.updateBatteryChoices
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SmartConnectEditorTest {
    private val saved = ConnectionProfiles(
        wifi = ProfileRules(primary = "wifi-primary", reserves = listOf("wifi-reserve"), autoConnect = true),
        mobile = ProfileRules(primary = "mobile-primary", reserves = listOf("mobile-reserve"), autoConnect = true),
    )

    @Test
    fun openingEitherEditorCannotSaveTheTabAsGlobalMode() {
        for (global in ProfileMode.entries) {
            val current = saved.copy(mode = global)
            for (tab in listOf(ProfileMode.Wifi, ProfileMode.Mobile)) {
                assertEquals(current, saved.copy(mode = tab).mergeProfileEditor(saved, current))
            }
        }
    }

    @Test
    fun savingWifiPreservesNewerMobileAndBatterySettings() {
        val wifi = saved.wifi.copy(primary = "new-wifi", autoSelect = true)
        val current = saved.copy(
            mobile = saved.mobile.copy(reserves = listOf("new-mobile-reserve")),
            wifi = saved.wifi.copy(smart = saved.wifi.smart.copy(saveBattery = false)),
        )
        val result = saved.copy(wifi = wifi).mergeProfileEditor(saved, current)
        assertEquals(wifi.copy(smart = current.wifi.smart), result.wifi)
        assertEquals(current.mobile, result.mobile)
    }

    @Test
    fun savingMobileAdvancedPreservesNewerWifiAndProtectionSettings() {
        val mobile = saved.mobile.copy(excludedCountries = setOf("DE"), smart = SmartOptions(maxAttempts = 9))
        val current = saved.copy(wifi = saved.wifi.copy(primary = "new-wifi"), requireLockdown = true)
        val result = saved.copy(mobile = mobile).mergeProfileEditor(saved, current)
        assertEquals(mobile, result.mobile)
        assertEquals(current.wifi, result.wifi)
        assertEquals(current.requireLockdown, result.requireLockdown)
    }

    @Test
    fun globalModesAndPreview7AssignmentsRoundTripThroughTheExistingCodec() {
        for (mode in ProfileMode.entries) {
            val settings = saved.copy(mode = mode, requireLockdown = true)
            val restored = ConnectionProfilesStorage.decode(ConnectionProfilesStorage.encode(settings))
            assertEquals(settings, restored)
        }
    }

    @Test
    fun savingBatteryChoicesRetainsProtectionAndIndependentRecoveryRules() {
        val settings = saved.copy(
            wifi = saved.wifi.copy(smart = SmartOptions(enabled = true, intervalSeconds = 45)),
            mobile = saved.mobile.copy(smart = SmartOptions(enabled = true, intervalSeconds = 30, maxAttempts = 9)),
            requireLockdown = true,
        )
        val wifiChanged = settings.updateBatteryChoices(wifi = false, mobile = null)
        assertEquals(settings.mobile, wifiChanged.mobile)
        assertEquals(45_000L, wifiChanged.wifi.smart.intervalMillis(systemSaver = false))
        val result = wifiChanged.updateBatteryChoices(wifi = null, mobile = false)
        assertEquals(wifiChanged.wifi, result.wifi)
        assertEquals(30_000L, result.mobile.smart.intervalMillis(systemSaver = false))
        assertEquals(settings, result.updateBatteryChoices(wifi = true, mobile = true))
    }
}

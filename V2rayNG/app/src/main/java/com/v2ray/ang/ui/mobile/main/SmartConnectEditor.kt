package com.v2ray.ang.ui.mobile.main

private fun <T> changed(draft: T, initial: T, current: T): T = if (draft == initial) current else draft

internal fun ConnectionProfiles.mergeProfileEditor(
    initial: ConnectionProfiles,
    current: ConnectionProfiles,
): ConnectionProfiles = current.copy(
    wifi = wifi.mergeEditor(initial.wifi, current.wifi),
    mobile = mobile.mergeEditor(initial.mobile, current.mobile),
    trustedEnabled = changed(trustedEnabled, initial.trustedEnabled, current.trustedEnabled),
    trustedWifi = changed(trustedWifi, initial.trustedWifi, current.trustedWifi),
    trustedActions = changed(trustedActions, initial.trustedActions, current.trustedActions),
)

private fun ProfileRules.mergeEditor(initial: ProfileRules, current: ProfileRules): ProfileRules = current.copy(
    primary = changed(primary, initial.primary, current.primary),
    reserves = changed(reserves, initial.reserves, current.reserves),
    excludedRegions = changed(excludedRegions, initial.excludedRegions, current.excludedRegions),
    excludedCountries = changed(excludedCountries, initial.excludedCountries, current.excludedCountries),
    keepCountry = changed(keepCountry, initial.keepCountry, current.keepCountry),
    lastCountry = changed(lastCountry, initial.lastCountry, current.lastCountry),
    autoConnect = changed(autoConnect, initial.autoConnect, current.autoConnect),
    autoSelect = changed(autoSelect, initial.autoSelect, current.autoSelect),
    smart = current.smart.copy(
        enabled = changed(smart.enabled, initial.smart.enabled, current.smart.enabled),
        intervalSeconds = changed(smart.intervalSeconds, initial.smart.intervalSeconds, current.smart.intervalSeconds),
        maxAttempts = changed(smart.maxAttempts, initial.smart.maxAttempts, current.smart.maxAttempts),
    ),
)

internal fun ConnectionProfiles.updateBatteryChoices(wifi: Boolean?, mobile: Boolean?): ConnectionProfiles = copy(
    wifi = this.wifi.copy(smart = this.wifi.smart.copy(saveBattery = wifi ?: this.wifi.smart.saveBattery)),
    mobile = this.mobile.copy(smart = this.mobile.smart.copy(saveBattery = mobile ?: this.mobile.smart.saveBattery)),
)

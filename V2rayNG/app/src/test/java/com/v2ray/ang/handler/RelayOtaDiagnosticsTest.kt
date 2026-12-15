package com.v2ray.ang.handler

import com.v2ray.ang.handler.UpdateCheckerManager.Failure
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RelayOtaDiagnosticsTest {
    @Test
    fun diagnosesManifestAndArchitectureFailuresWithoutRelaxingChecks() {
        val pkg = "com.v2ray.ang.glass"
        fun reason(
            packageName: String = pkg, version: String = "2.0.5", code: Long = 4000822,
            sdk: Int = 37, debug: Boolean = false, arm64: Boolean = true,
        ) = UpdateCheckerManager.upgradeFailure(packageName, version, code, pkg, "2.0.5", 4000821,
            "2.0.5", 24, sdk, debug, arm64, 4000822)

        assertNull(reason())
        assertEquals(Failure.Package, reason(packageName = "com.v2ray.ang"))
        assertEquals(Failure.Version, reason(code = 4000821))
        assertEquals(Failure.Version, reason(code = 4000823))
        assertEquals(Failure.Version, reason(version = "2.0.4"))
        assertEquals(Failure.AndroidVersion, reason(sdk = 23))
        assertEquals(Failure.Debug, reason(debug = true))
        assertEquals(Failure.Architecture, reason(arm64 = false))
    }

    @Test
    fun preservesTheRawFallbackAndRejectsUntrustedRedirectTargets() {
        assertTrue(UpdateCheckerManager.isTrustedTransport("https://raw.githubusercontent.com/itwin20-sketch/v2rayNG/file.apk"))
        assertTrue(UpdateCheckerManager.isTrustedTransport("https://release-assets.githubusercontent.com/file.apk"))
        assertFalse(UpdateCheckerManager.isTrustedTransport("https://raw.githubusercontent.com.example.org/file.apk"))
        assertFalse(UpdateCheckerManager.isTrustedTransport("http://raw.githubusercontent.com/file.apk"))
        assertFalse(UpdateCheckerManager.isTrustedTransport("https://raw.githubusercontent.com:8443/file.apk"))
    }

    @Test
    fun removesMarkdownFromCachedReleaseNotes() {
        assertEquals(
            "Preview 2\n\n• Новая палитра и иконки\n• Исходники",
            UpdateCheckerManager.plainReleaseNotes(
                "## Preview 2\n\n- **Новая палитра** и `иконки`\n- [Исходники](https://github.com/itwin20-sketch/v2rayNG)"
            ),
        )
    }
}

package com.v2ray.ang.handler

import java.io.IOException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RelayOtaTraceTest {
    @Test
    fun keepsOnlyTrustedHostFromDownloadAndSignedRedirectUrls() {
        assertEquals("raw.githubusercontent.com", RelayOtaTrace.publicSource(
            "https://raw.githubusercontent.com/itwin20-sketch/v2rayNG/private-path?token=secret#fragment"
        ))
        assertEquals("release-assets.githubusercontent.com", RelayOtaTrace.publicSource(
            "https://release-assets.githubusercontent.com/object?signature=secret"
        ))
        assertEquals("blocked", RelayOtaTrace.publicSource("https://private.example/config?token=secret"))
        assertEquals("blocked", RelayOtaTrace.publicSource("https://user:pass@raw.githubusercontent.com/file"))
    }

    @Test
    fun reportsExceptionTypesWithoutMessagesOrStackTraces() {
        val cause = SecurityException("token=secret; path=/data/user/0/private")
        val error = IOException("https://private.example/?key=secret", cause)
        assertEquals("java.io.IOException > java.lang.SecurityException", RelayOtaTrace.exceptionTypes(error))
    }

    @Test
    fun limitsExportablePackageAndChecksumValues() {
        assertEquals("different", RelayOtaTrace.publicPackage("com.personal.sensitive"))
        assertEquals("com.v2ray.ang.glass", RelayOtaTrace.publicPackage("com.v2ray.ang.glass"))
        assertEquals("invalid", RelayOtaTrace.publicDigest("secret\nInjected: valid"))
        assertEquals("a".repeat(64), RelayOtaTrace.publicDigest("A".repeat(64)))
        assertEquals("absent", RelayOtaTrace.publicDigest(null))
    }
}

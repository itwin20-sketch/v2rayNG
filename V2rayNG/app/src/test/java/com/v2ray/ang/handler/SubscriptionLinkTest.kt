package com.v2ray.ang.handler

import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.dto.entities.SubscriptionUsageInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SubscriptionLinkTest {
    @Test
    fun `links accept surrounding spaces and international host names`() {
        assertEquals("xn--bcher-kva.example", subscriptionLinkUri(" https://bücher.example/sub ")?.host)
        assertNull(subscriptionLinkUri("https:///missing-host"))
        assertNull(subscriptionLinkUri("file:///private/sub"))
    }

    @Test
    fun `names prefer a user label then a provider title then a host`() {
        val item = SubscriptionItem(
            url = "https://example.com/private/token?key=value",
            remarks = "  My plan  ",
            usageInfo = SubscriptionUsageInfo(title = " Provider "),
        )
        assertEquals("My plan", subscriptionDisplayName(item))
        assertEquals("Provider", subscriptionDisplayName(item.copy(remarks = "import sub")))
        assertEquals("Provider", subscriptionDisplayName(item.copy(remarks = "example.com")))
        assertEquals("example.com", subscriptionDisplayName(item.copy(remarks = "", usageInfo = null)))
        assertNull(subscriptionDisplayName(SubscriptionItem()))
    }
}

package com.v2ray.ang.handler

import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.Utils
import java.net.URI

internal fun subscriptionLinkUri(value: String): URI? =
    runCatching { URI(Utils.fixIllegalUrl(HttpUtil.toIdnUrl(value.trim()))) }.getOrNull()?.takeIf {
        (it.scheme.equals("https", ignoreCase = true) || it.scheme.equals("http", ignoreCase = true)) &&
            !it.host.isNullOrBlank()
    }

internal fun subscriptionDisplayName(subscription: SubscriptionItem): String? {
    val host = subscriptionLinkUri(subscription.url)?.host
    val named = subscription.remarks.trim().takeUnless { it.isEmpty() || it == "import sub" || it == host }
    return named ?: subscription.usageInfo?.title?.trim()?.takeIf(String::isNotEmpty) ?: host
}

package com.v2ray.ang.ui.mobile.compose

private val transportSuffix = Regex(
    """(?i)(?:\s*(?:[|·/]|\s[-–]\s)\s*(?:vless|vmess|tcp|reality|tls|xhttp|grpc|xtls-rprx-vision|ws|custom))+$"""
)

internal fun compactLabel(label: String): String {
    val trimmed = label.trim()
    return trimmed.replace(transportSuffix, "").trim().ifBlank { trimmed }
}

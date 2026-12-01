package com.v2ray.ang.dto

data class GroupMapItem(
    var id: String,
    var remarks: String,
    val subscriptionTitle: String? = null,
    val enabled: Boolean = true,
    val catalogColor: Int? = null,
)

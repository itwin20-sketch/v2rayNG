package com.v2ray.ang.dto

data class CheckUpdateResult(
    val hasUpdate: Boolean,
    val latestVersion: String? = null,
    val releaseNotes: String? = null,
    val downloadUrl: String? = null,
    val error: String? = null,
    val abi: String? = null,
    val size: Long = -1,
    val sha256: String? = null,
    val checksumUrl: String? = null,
    val releaseTitle: String? = null,
)

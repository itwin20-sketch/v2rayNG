package com.v2ray.ang.dto

import java.io.Serializable

/** One delay-test outcome delivered from the task process to the UI. */
data class RealPingResult(
    val guid: String,
    val delayMillis: Long,
    val measurementKey: String = "",
    val measuredAt: Long = 0,
    val unverified: Boolean = false,
    val verificationIssue: PingVerificationIssue? = null,
    val failure: PingFailure? = null,
) : Serializable

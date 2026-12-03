package com.v2ray.ang.handler

import javax.crypto.spec.SecretKeySpec
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class TaskerCommandAuthorizationTest {
    @Test
    fun proofsBindTheDeviceKeyActionAndProfile() {
        val key = SecretKeySpec(ByteArray(32) { 17 }, "HmacSHA256")
        val otherDevice = SecretKeySpec(ByteArray(32) { 31 }, "HmacSHA256")
        val proof = TaskerCommandAuthorization.sign(key, true, "profile-a")
        assertArrayEquals(proof, TaskerCommandAuthorization.sign(key, true, "profile-a"))
        assertFalse(proof.contentEquals(TaskerCommandAuthorization.sign(key, false, "profile-a")))
        assertFalse(proof.contentEquals(TaskerCommandAuthorization.sign(key, true, "profile-b")))
        assertFalse(proof.contentEquals(TaskerCommandAuthorization.sign(otherDevice, true, "profile-a")))
        assertFalse(TaskerCommandAuthorization.verify(true, "profile-a", null))
    }
}

package com.v2ray.ang.handler

import com.v2ray.ang.dto.DoctorServiceRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DoctorServiceRequestTest {
    @Test
    fun sendsOnlyBoundedCatalogIdentifiersAndSessionGuid() {
        val probe = DoctorServiceRequest("profile-1", emptySet())
        val batch = DoctorServiceRequest("profile-2", setOf("youtube", "custom-1"))
        assertEquals(probe, DoctorServiceRequest.decode(probe.encode()))
        assertEquals(batch, DoctorServiceRequest.decode(batch.encode()))
        assertNull(DoctorServiceRequest.decode("Services|profile-1|https://example.com"))
        assertNull(DoctorServiceRequest.decode("Services||youtube"))
        assertNull(DoctorServiceRequest.decode("Services|profile-1|" + (1..33).joinToString(",")))
    }
}

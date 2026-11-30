package com.zerok.lighthub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NanlinkMeshAddressTest {
    @Test fun restoresMeshAddressFromCurrentAndLegacyRecords() {
        assertEquals(42, nanlinkMeshAddress(42, "custom:nanlink:2"))
        assertEquals(2, nanlinkMeshAddress(0, "custom:nanlink:2"))
        assertNull(nanlinkMeshAddress(0, "custom:nanlink:32768"))
        assertNull(nanlinkMeshAddress(0, "nanlink-pod"))
        assertNull(nanlinkMeshAddress(0, "custom:other:2"))
    }
}

package com.zerok.lighthub.mesh.nordic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BindingCodecTest {
    @Test
    fun roundTripsNanlinkAndNegativeVendorModels() {
        for (b in listOf(
            NordicMeshStack.Binding(3, 0x11111111, 1),
            NordicMeshStack.Binding(2, 0xAE86AE86.toInt(), 0), // Lumin model id is negative as Int
        )) {
            assertEquals(b, NordicMeshStack.parseBinding(NordicMeshStack.encodeBinding(b)))
        }
    }

    @Test
    fun rejectsDamagedRecords() {
        assertNull(NordicMeshStack.parseBinding(""))
        assertNull(NordicMeshStack.parseBinding("3:x:1"))
        assertNull(NordicMeshStack.parseBinding("3:1"))
    }
}

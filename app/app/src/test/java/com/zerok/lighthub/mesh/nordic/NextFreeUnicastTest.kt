package com.zerok.lighthub.mesh.nordic

import org.junit.Assert.assertEquals
import org.junit.Test

class NextFreeUnicastTest {
    @Test
    fun emptyNetworkSkipsThePhoneAddress() {
        // Real failure: the lamp got 0x0001, the phone's own source address.
        assertEquals(2, NordicMeshStack.nextFreeUnicast(1, emptyList()))
    }

    @Test
    fun goesPastTheLastElementOfEveryNode() {
        assertEquals(6, NordicMeshStack.nextFreeUnicast(1, listOf(2, 5, 3)))
    }

    @Test
    fun missingProvisionerAddressStillStartsAtOne() {
        assertEquals(1, NordicMeshStack.nextFreeUnicast(null, emptyList()))
    }
}

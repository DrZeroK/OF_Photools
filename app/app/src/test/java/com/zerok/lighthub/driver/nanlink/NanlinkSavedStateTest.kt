package com.zerok.lighthub.driver.nanlink

import com.zerok.lighthub.driver.nanlink.NanlinkMeshDriver.NanlinkSavedState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NanlinkSavedStateTest {
    @Test
    fun roundTrips() {
        for (s in listOf(
            NanlinkSavedState(62, 62, 5600, -40),
            NanlinkSavedState(0, 35, 3200, 150), // off, remembers the level to come back to
            NanlinkSavedState(10, 10, null, 0), // brightness only, no colour temperature yet
        )) {
            assertEquals(s, NanlinkSavedState.parse(s.encode()))
        }
    }

    @Test
    fun rejectsDamagedOrOutOfRange() {
        assertNull(NanlinkSavedState.parse("62:62:5600"))
        assertNull(NanlinkSavedState.parse("120:62:5600:0"))
        assertNull(NanlinkSavedState.parse("62:0:5600:0"))
        assertNull(NanlinkSavedState.parse("62:62:5600:400"))
    }
}

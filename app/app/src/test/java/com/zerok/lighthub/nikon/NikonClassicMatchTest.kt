package com.zerok.lighthub.nikon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NikonClassicMatchTest {
    @Test
    fun exactAndAlphanumericNamesMatch() {
        assertTrue(nikonClassicNameMatches("Z f", "Z f", ""))
        assertTrue(nikonClassicNameMatches("Z_f_6044538", "Z f 6044538", "6044538"))
    }

    @Test
    fun serialSuffixMatches() {
        assertTrue(nikonClassicNameMatches("Nikon Z8 6044538", "Z_8_6044538", "6044538"))
    }

    @Test
    fun truncatedDiscoveryNameMatchesByPrefix() {
        assertTrue(nikonClassicNameMatches("Z_8_6044", "Z_8_6044538", ""))
    }

    @Test
    fun unrelatedOrBlankNamesDoNotMatch() {
        assertFalse(nikonClassicNameMatches("Z_9_1111111", "Z_8_6044538", "6044538"))
        assertFalse(nikonClassicNameMatches(null, "Z_8_6044538", "6044538"))
        assertFalse(nikonClassicNameMatches("  ", "Z_8_6044538", ""))
    }
}

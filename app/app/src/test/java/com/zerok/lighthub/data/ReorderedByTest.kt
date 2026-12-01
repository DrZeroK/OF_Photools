package com.zerok.lighthub.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ReorderedByTest {
    private val list = listOf("a", "X", "b", "c")

    @Test
    fun subsetReusesItsOwnSlots() =
        assertEquals(listOf("c", "X", "a", "b"), list.reorderedBy(listOf("c", "a", "b")) { it })

    @Test
    fun unknownKeysAreIgnored() =
        assertEquals(listOf("b", "X", "a", "c"), list.reorderedBy(listOf("zz", "b", "a")) { it })

    @Test
    fun fullListTakesGivenOrder() =
        assertEquals(listOf("c", "b", "X", "a"), list.reorderedBy(listOf("c", "b", "X", "a")) { it })
}

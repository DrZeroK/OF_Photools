package com.zerok.lighthub.data

import com.zerok.lighthub.core.driver.BaseLightDriver
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.LightDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class DriverReuseTest {
    private class FakeDriver(device: LightDevice) : BaseLightDriver(device) {
        override suspend fun connect() = Unit
        override suspend fun disconnect() = Unit
    }

    private fun device(id: String, name: String = id) =
        LightDevice(id = id, name = name, brand = Brand.SJTY, address = "", capabilities = setOf(Capability.BRIGHTNESS))

    private val created = mutableListOf<LightDriver>()
    private val create: (LightDevice) -> LightDriver = { FakeDriver(it).also(created::add) }

    @Test
    fun addingADeviceKeepsTheOtherDrivers() {
        val a = device("a")
        val before = reuseDrivers(emptyList(), listOf(a), create)
        created.clear()

        val after = reuseDrivers(before, listOf(a, device("b")), create)

        assertSame(before[0], after[0])
        assertEquals(listOf("b"), created.map { it.device.id })
        assertEquals(emptyList<LightDriver>(), droppedDrivers(before, after))
    }

    @Test
    fun removedAndChangedDevicesAreDropped() {
        val before = reuseDrivers(emptyList(), listOf(device("a"), device("b"), device("c")), create)

        // "a" unchanged, "b" renamed, "c" removed.
        val after = reuseDrivers(before, listOf(device("a"), device("b", name = "renamed")), create)

        assertSame(before[0], after[0])
        assertNotSame(before[1], after[1])
        assertEquals("renamed", after[1].device.name)
        assertEquals(listOf(before[1], before[2]), droppedDrivers(before, after))
    }

    @Test
    fun orderFollowsTheDeviceList() {
        val before = reuseDrivers(emptyList(), listOf(device("a"), device("b")), create)

        val after = reuseDrivers(before, listOf(device("b"), device("a")), create)

        assertEquals(listOf(before[1], before[0]), after)
        assertEquals(emptyList<LightDriver>(), droppedDrivers(before, after))
    }
}

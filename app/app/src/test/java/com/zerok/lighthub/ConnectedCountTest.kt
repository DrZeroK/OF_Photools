package com.zerok.lighthub

import com.zerok.lighthub.core.driver.BaseLightDriver
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.LightDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectedCountTest {
    private class FakeDriver(id: String) : BaseLightDriver(
        LightDevice(id = id, name = id, brand = Brand.SJTY, address = "", capabilities = setOf(Capability.BRIGHTNESS)),
    ) {
        override suspend fun connect() = setConnection(ConnectionState.Connected)
        override suspend fun disconnect() = setConnection(ConnectionState.Disconnected)
    }

    private suspend fun MutableStateFlow<List<LightDriver>>.awaitCount(n: Int) =
        withTimeout(2_000) { connectedCount(this@awaitCount).first { it == n } }

    @Test
    fun followsConnectionsAndTheDriverList() = runBlocking {
        val a = FakeDriver("a")
        val b = FakeDriver("b")
        val drivers = MutableStateFlow<List<LightDriver>>(emptyList())
        assertEquals(0, drivers.awaitCount(0))

        drivers.value = listOf(a, b)
        a.connect()
        assertEquals(1, drivers.awaitCount(1))
        b.connect()
        assertEquals(2, drivers.awaitCount(2))

        // A removed driver stops counting even though it still says Connected.
        drivers.value = listOf(a)
        assertEquals(1, drivers.awaitCount(1))
        a.disconnect()
        assertEquals(0, drivers.awaitCount(0))
    }
}

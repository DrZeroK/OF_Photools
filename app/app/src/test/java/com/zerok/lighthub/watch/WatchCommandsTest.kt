package com.zerok.lighthub.watch

import com.zerok.lighthub.core.driver.BaseLightDriver
import com.zerok.lighthub.core.model.*
import com.zerok.lighthub.data.Scene
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WatchCommandsTest {
    @Test fun chunksStayUnderOneKilobyteAndReassemble() {
        val text = "灯".repeat(700) + "😀".repeat(200) + "end"
        val chunks = watchChunks(text)
        assertTrue(chunks.all { it.size < 1024 })
        val parts = chunks.map { String(it, Charsets.UTF_8) }
        parts.forEachIndexed { i, part -> assertTrue(part.startsWith("$i/${parts.size}\n")) }
        assertEquals(text, parts.joinToString("") { it.substringAfter('\n') })
    }

    @Test fun dispatchValidatesBeforeConnectingAndUsesSelectedLampAndPlan() = runBlocking {
        val lamp = object : BaseLightDriver(LightDevice("key", "主灯", Brand.LTF, "", capabilities = setOf(Capability.BRIGHTNESS))) {
            var writes = 0
            override suspend fun connect() = setConnection(ConnectionState.Connected)
            override suspend fun disconnect() = setConnection(ConnectionState.Disconnected)
            override suspend fun setBrightness(value: Int) { super.setBrightness(value); writes = value }
        }
        val plan = Scene("evening", "夜景", emptyList())
        var applied = false
        suspend fun request(op: String, id: String, value: Int = 0) =
            watchReply(JSONObject().put("op", op).put("id", id).put("value", value), listOf(lamp), listOf(plan)) {
                assertEquals(plan, it)
                applied = true
                0
            }
        assertEquals("主灯", request("list", "").getJSONArray("lights").getJSONObject(0).getString("name"))
        request("brightness", "missing", 100)
        request("kelvin", "key", 5500)
        request("brightness", "key", 1001)
        assertEquals(ConnectionState.Disconnected, lamp.connectionState.value)
        request("brightness", "key", 450)
        assertEquals(450, lamp.writes)
        request("plan", "missing")
        assertFalse(applied)
        request("plan", "evening")
        assertTrue(applied)
    }
}

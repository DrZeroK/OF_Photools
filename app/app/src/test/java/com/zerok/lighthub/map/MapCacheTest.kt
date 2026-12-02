package com.zerok.lighthub.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MapCacheTest {
    @Test
    fun clearArchivesOnlyActiveMapTiles() {
        val root = Files.createTempDirectory("ofphotools-map-cache-test-").toFile().canonicalFile
        val data = File(root, "amap/data_v6")
        listOf("mapcache", "online", "offline").forEach { name ->
            val folder = File(data, name)
            assertTrue(folder.mkdirs())
            File(folder, "marker").writeText(name)
        }

        assertEquals(14L, MapCache.bytes(root))
        assertTrue(MapCache.clear(root))
        assertEquals(0L, MapCache.bytes(root))
        assertFalse(MapCache.clear(root))
        assertEquals("offline", File(data, "offline/marker").readText())

        val archive = File(root, "amap-cache-archive").listFiles()!!.single()
        assertEquals("mapcache", File(archive, "mapcache/marker").readText())
        assertEquals("online", File(archive, "online/marker").readText())
        val recordedSources = File(archive, "source.txt").readLines().drop(1)
        assertEquals(listOf(File(data, "mapcache").absolutePath, File(data, "online").absolutePath), recordedSources)
    }
}

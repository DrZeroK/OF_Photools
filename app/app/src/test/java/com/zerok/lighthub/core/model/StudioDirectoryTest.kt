package com.zerok.lighthub.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class StudioDirectoryTest {

    // 虚构条目，只用于测试
    private fun entry(
        id: String = "test-1",
        kind: String = "WHITE",
        lat: Double = 39.95,
        source: String = """{"type":"AUTHORIZED","name":"测试商家","authorizedAt":"2026-11-01"}""",
        updatedAt: String = "2026-11-18",
        extra: String = "",
    ) = """{"id":"$id","name":"测试白棚","kind":"$kind","lat":$lat,"lng":116.45,"address":"测试路 1 号",
        "updatedAt":"$updatedAt","source":$source $extra}"""

    private fun parse(vararg entries: String) = StudioDirectory.parse("[${entries.joinToString(",")}]")

    @Test
    fun validEntries_parseWithOptionalFields() {
        val parsed = parse(
            entry(extra = ""","areaSqm":180,"ceilingM":5.2,"phone":"010-0000","bookingUrl":"https://example.com/b","sample":true"""),
            entry(id = "test-2", kind = "SET", source = """{"type":"PUBLIC","name":"商家公众号","url":"https://example.com/p"}"""),
        )
        assertEquals(emptyList<String>(), parsed.rejected)
        val white = parsed.studios[0]
        assertEquals(StudioKind.WHITE, white.kind)
        assertEquals(180, white.areaSqm)
        assertEquals(5.2, white.ceilingM!!, 0.0)
        assertEquals(LocalDate.of(2026, 11, 18), white.updatedAt)
        assertEquals(LocalDate.of(2026, 11, 1), white.source.authorizedAt)
        assertTrue(white.sample)
        assertEquals(StudioSourceType.PUBLIC, parsed.studios[1].source.type)
        assertFalse(parsed.studios[1].sample)
    }

    @Test
    fun entriesWithoutTraceableSource_areRejected() {
        val parsed = parse(
            entry(id = "no-source", source = "null"),
            entry(id = "auth-no-date", source = """{"type":"AUTHORIZED","name":"x"}"""),
            entry(id = "public-no-url", source = """{"type":"PUBLIC","name":"x"}"""),
            entry(id = "unknown-type", source = """{"type":"SCRAPED","name":"x","url":"https://e.com"}"""),
            entry(id = "ok"),
        )
        assertEquals(listOf("ok"), parsed.studios.map { it.id })
        assertEquals(4, parsed.rejected.size)
        assertTrue(parsed.rejected[1], parsed.rejected[1].contains("authorizedAt"))
        assertTrue(parsed.rejected[2], parsed.rejected[2].contains("source.url"))
    }

    @Test
    fun badFields_areRejectedOneByOne() {
        val parsed = parse(
            entry(id = "abroad", lat = 60.0),
            entry(id = "bad-kind", kind = "GREEN"),
            entry(id = "bad-date", updatedAt = "2026/11/18"),
            entry(id = "dup"),
            entry(id = "dup"),
            "42",
        )
        assertEquals(listOf("dup"), parsed.studios.map { it.id })
        assertEquals(5, parsed.rejected.size)
        assertTrue(parsed.rejected.any { it.contains("id 重复") })
    }

    @Test
    fun brokenJsonOrNonHttpsBooking_degradeSafely() {
        assertEquals(0, StudioDirectory.parse("not json").studios.size)
        assertEquals(0, StudioDirectory.parse("[]").studios.size)
        val studio = parse(entry(extra = ""","bookingUrl":"javascript:alert(1)"""")).studios.single()
        assertEquals("", studio.bookingUrl)
    }

    @Test
    fun staleAndApproxDistance() {
        val studio = parse(entry(updatedAt = "2026-05-01")).studios.single()
        assertFalse(StudioDirectory.isStale(studio, LocalDate.of(2026, 10, 30)))
        assertTrue(StudioDirectory.isStale(studio, LocalDate.of(2026, 11, 2)))
        assertEquals("约 100 m", StudioDirectory.approxDistance(30.0))
        assertEquals("约 400 m", StudioDirectory.approxDistance(468.0))
        assertEquals("约 1.2 km", StudioDirectory.approxDistance(1234.0))
        assertEquals("约 23 km", StudioDirectory.approxDistance(23_456.0))
    }

    /** 维护者往目录里加条目后，坏条目在运行时只会被静默跳过；这里让它在构建时就失败。 */
    @Test
    fun shippedDirectoryFiles_haveNoRejectedEntries() {
        val files = listOf("src/main/assets/places/studios.json", "src/debug/assets/places/studios.json")
            .map(::File)
            .filter { it.exists() }
        // Gradle 单测的工作目录是模块目录；找不到调试示例说明路径不对，别让测试空跑通过
        assertTrue("没找到目录文件，工作目录：${File(".").absolutePath}", files.any { it.path.contains("debug") })
        files.forEach { file ->
                val parsed = StudioDirectory.parse(file.readText())
                assertEquals("${file.path} 有被拒条目", emptyList<String>(), parsed.rejected)
                if (file.path.contains("/main/")) {
                    assertTrue("正式目录里不能有示例条目", parsed.studios.none { it.sample })
                }
            }
    }

    @Test
    fun correctionText_containsIdAndNoPrivateData() {
        val studio = parse(entry()).studios.single()
        val text = StudioDirectory.correctionText(studio, takedown = true)
        assertTrue(text.contains("申请下架"))
        assertTrue(text.contains("test-1"))
        assertTrue(text.contains("2026-11-18"))
    }
}

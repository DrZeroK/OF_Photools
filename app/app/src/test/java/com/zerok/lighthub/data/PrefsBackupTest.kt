package com.zerok.lighthub.data

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

class PrefsBackupTest {
    private val backups = mutableListOf<String>()
    private val backup: (String, Exception) -> Unit = { raw, _ -> backups += raw }
    private val parse: (String) -> List<String> = { raw ->
        val array = JSONArray(raw)
        (0 until array.length()).map { array.getString(it) }
    }

    @Test
    fun readableTextIsParsedWithoutBackup() {
        assertEquals(listOf("a", "b"), parseOrBackup("[\"a\",\"b\"]", emptyList(), backup, parse))
        assertEquals(emptyList<String>(), backups)
    }

    @Test
    fun missingKeyIsTheFallbackWithoutBackup() {
        assertEquals(emptyList<String>(), parseOrBackup(null, emptyList(), backup, parse))
        assertEquals(emptyList<String>(), backups)
    }

    @Test
    fun unreadableTextIsBackedUpVerbatim() {
        val corrupt = "[\"a\", {broken"
        assertEquals(emptyList<String>(), parseOrBackup(corrupt, emptyList(), backup, parse))
        assertEquals(listOf(corrupt), backups)
    }

    @Test
    fun aParserFailureOtherThanJsonIsBackedUpToo() {
        // e.g. Brand.valueOf on a brand an older build does not know.
        val raw = "[\"FUTURE_BRAND\"]"
        val result = parseOrBackup(raw, emptyList<String>(), backup) { error("unknown brand") }
        assertEquals(emptyList<String>(), result)
        assertEquals(listOf(raw), backups)
    }
}

package com.zerok.lighthub.data

import android.content.SharedPreferences
import android.util.Log

/**
 * Parses [raw]; when parsing fails, hands the untouched text to [backup] and returns [fallback].
 * Without the backup, the next save would overwrite the only copy of data the app could not read
 * (for example a brand an older build does not know yet).
 */
internal fun <T> parseOrBackup(raw: String?, fallback: T, backup: (String, Exception) -> Unit, parse: (String) -> T): T {
    if (raw == null) return fallback
    return try {
        parse(raw)
    } catch (e: Exception) {
        backup(raw, e)
        fallback
    }
}

/** [parseOrBackup] for [key]: unreadable text is kept under `<key>.corrupt.<hash>`, which later saves never touch. */
internal fun <T> SharedPreferences.readOrBackup(key: String, fallback: T, parse: (String) -> T): T =
    parseOrBackup(getString(key, null), fallback, { raw, e ->
        val backupKey = "$key.corrupt.${raw.hashCode().toUInt().toString(16)}"
        Log.e("LightHub", "Could not read saved \"$key\"; kept the original as \"$backupKey\"", e)
        edit().putString(backupKey, raw).apply()
    }, parse)

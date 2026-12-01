package com.zerok.lighthub.driver

import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.protocol.ffi.ProtocolEffect
import com.zerok.lighthub.protocol.ffi.ProtocolException

/*
 * Bridge to the Rust protocol core (`protocol/`, bindings in com.zerok.lighthub.protocol.ffi).
 * The *Frame objects keep their Kotlin APIs and delegate every encode/decode to Rust;
 * `protocol/tests/golden.txt` pins the bytes on both sides.
 */

/** Rust reports bad arguments as [ProtocolException]; Kotlin callers expect [IllegalArgumentException]. */
internal inline fun <T> rust(block: () -> T): T = try {
    block()
} catch (e: ProtocolException) {
    throw IllegalArgumentException(e.message, e)
}

// Both enums list the same effects in the same order; the generated names differ (STROBE1 vs STROBE_1).
internal fun EffectType.toProtocol(): ProtocolEffect = ProtocolEffect.entries[ordinal]

internal fun ProtocolEffect.toModel(): EffectType = EffectType.entries[ordinal]

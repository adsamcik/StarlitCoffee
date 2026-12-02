package com.adsamcik.starlitcoffee.benchmark

import dev.tracebox.Tracebox
import dev.tracebox.api.DiagnosticHistory
import dev.tracebox.api.DiagnosticHistoryQuery
import dev.tracebox.api.generated.GeneratedEventId
import dev.tracebox.api.generated.GeneratedLogRecord
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.ByteBuffer
import java.security.MessageDigest

/** A local test receipt of selected, already privacy-transformed Tracebox records. */
internal object ScanTraceboxReceipt {
    private const val QUERY_LIMIT = 2_000
    private val code = Regex("[A-Z][A-Z_0-9]{0,63}")
    private val numericKeys = setOf(
        "ms", "session", "gen", "work", "photo", "blocks", "lines", "chars", "attempt", "count", "photos",
        "queue", "fields", "seen", "plan", "try", "tokens", "prompt", "out", "error_code", "generation", "seq",
    )
    private val layouts = listOf(
        Layout(
            "step", "Scan",
            "step outcome ms session gen work photo pass provider blocks lines chars reason attempt",
        ),
        Layout("field", "Scan", "field at decision reason source count session gen work photo pass"),
        Layout("lifecycle", "Scan", "event session gen work mode photos ms queue fields at seen plan try ai outcome failure"),
        Layout("ai", "AI", "pass status ms tokens prompt out error_code reason session generation work photos mode ready"),
        Layout("request", "AI request", "pass at ms seq session generation work"),
    ).associateBy(Layout::fingerprint)

    /** Called off-main. A disabled or restricted history stays unavailable. */
    fun collect(sessionKey: Long, sinceMillis: Long): JsonObject {
        val query = DiagnosticHistoryQuery(
            limit = QUERY_LIMIT,
            sinceMillis = sinceMillis,
            eventIds = setOf(GeneratedEventId.LOGRECORD),
        )
        val history = try {
            Tracebox.current()?.recentDiagnostics(query)
        } catch (_: RuntimeException) {
            return receipt("query_failed")
        }
        val entries = (history as? DiagnosticHistory.Available)?.entries ?: return receipt("unavailable")
        val events = entries.mapNotNull { entry ->
            val log = entry.record as? GeneratedLogRecord ?: return@mapNotNull null
            project(log, entry.observedAtMillis, sessionKey)
        }
        return receipt(
            status = if (events.isEmpty()) "no_matching_events" else "captured",
            queryLimitReached = entries.size == QUERY_LIMIT,
            events = events,
        )
    }

    internal fun project(record: GeneratedLogRecord, observedAtMillis: Long, sessionKey: Long): JsonObject? {
        if (record.privacy_flags != 0u) return null
        val layout = layouts[record.template_fingerprint] ?: return null
        val prefix = "${layout.prefix} "
        if (!record.rendered_message.startsWith(prefix)) return null
        val tokens = record.rendered_message.removePrefix(prefix).split(' ')
        if (tokens.size != layout.keys.size) return null
        val fields = linkedMapOf<String, JsonPrimitive>()
        layout.keys.forEachIndexed { index, key ->
            val keyPrefix = "$key="
            val token = tokens[index]
            if (!token.startsWith(keyPrefix)) return null
            fields[key] = value(key, token.removePrefix(keyPrefix)) ?: return null
        }
        if (fields["session"] != JsonPrimitive(sessionKey)) return null
        return buildJsonObject {
            put("kind", layout.kind)
            put("observedAtMs", observedAtMillis)
            put("monotonicMs", (record.monotonic_time_ns / 1_000_000uL).toLong())
            put("fields", JsonObject(fields))
        }
    }

    private fun value(key: String, token: String): JsonPrimitive? = when {
        token == "null" -> JsonNull
        key in numericKeys -> token.toLongOrNull()?.let { JsonPrimitive(it) }
        key == "ai" -> token.toBooleanStrictOrNull()?.let { JsonPrimitive(it) }
        code.matches(token) -> JsonPrimitive(token)
        else -> null
    }

    private fun receipt(
        status: String,
        queryLimitReached: Boolean = false,
        events: List<JsonObject> = emptyList(),
    ) = buildJsonObject {
        put("status", status)
        put("queryLimitReached", queryLimitReached)
        put("events", JsonArray(events))
    }

    private class Layout(val kind: String, val prefix: String, fields: String) {
        val keys = fields.split(' ')

        // The pinned Tracebox log receipt fingerprints the static template with the first 64 bits of SHA-256.
        val fingerprint: ULong = ByteBuffer.wrap(
            MessageDigest.getInstance("SHA-256").digest(
                keys.joinToString(separator = " ", prefix = "$prefix ") { "$it={}" }.toByteArray(Charsets.UTF_8),
            ),
        ).long.toULong()
    }
}

package com.adsamcik.starlitcoffee.benchmark

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.tracebox.api.generated.GeneratedLogRecord
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScanTraceboxReceiptTest {
    @Test
    fun keepsTypedPassAndManualEntryForTheSelectedScan() {
        val pass = "Scan step=OCR_PASS outcome=OK ms=12 session=-61 gen=8 work=9 " +
            "photo=0 pass=ORIGINAL provider=null blocks=2 lines=3 chars=29 reason=null attempt=null"
        val ocr = checkNotNull(ScanTraceboxReceipt.project(log(pass, OCR_TEMPLATE), 200L, sessionKey = -61L))
        assertEquals(JsonPrimitive("step"), ocr["kind"])
        assertEquals(JsonPrimitive(200L), ocr["observedAtMs"])
        assertEquals(JsonPrimitive(1L), ocr["monotonicMs"])
        val ocrFields = ocr.getValue("fields").jsonObject
        assertEquals(JsonPrimitive(12L), ocrFields["ms"])
        assertEquals(JsonPrimitive("ORIGINAL"), ocrFields["pass"])
        assertEquals(JsonNull, ocrFields["provider"])

        val entry = "Scan field=NAME at=REVIEW decision=MANUAL_ENTRY reason=null source=null count=null " +
            "session=-61 gen=8 work=9 photo=null pass=null"
        val decision = checkNotNull(ScanTraceboxReceipt.project(log(entry, FIELD_TEMPLATE), 201L, sessionKey = -61L))
        assertEquals(JsonPrimitive("field"), decision["kind"])
        assertEquals(JsonPrimitive("MANUAL_ENTRY"), decision.getValue("fields").jsonObject["decision"])
    }

    @Test
    fun keepsTypedInferenceMilestoneForTheSelectedScan() {
        val entry = "AI request pass=TRANSLATE at=HANDLE_READY ms=91 seq=7 session=-61 generation=8 work=9"
        val projected = checkNotNull(ScanTraceboxReceipt.project(log(entry, REQUEST_TEMPLATE), 200L, sessionKey = -61L))
        assertEquals(JsonPrimitive("request"), projected["kind"])
        val fields = projected.getValue("fields").jsonObject
        assertEquals(JsonPrimitive("HANDLE_READY"), fields["at"])
        assertEquals(JsonPrimitive(7L), fields["seq"])
        assertNull(ScanTraceboxReceipt.project(log(entry, REQUEST_TEMPLATE), 200L, sessionKey = 61L))
    }

    @Test
    fun excludesOtherScansAndUnknownOrPrivateRecords() {
        val entry = "Scan field=NAME at=REVIEW decision=MANUAL_ENTRY reason=null source=null count=null " +
            "session=-61 gen=8 work=9 photo=null pass=null"
        assertNull(ScanTraceboxReceipt.project(log(entry, FIELD_TEMPLATE), 200L, sessionKey = 61L))
        assertNull(ScanTraceboxReceipt.project(log(entry, 1uL), 200L, sessionKey = -61L))
        assertNull(ScanTraceboxReceipt.project(log(entry, FIELD_TEMPLATE, privacyFlags = 2u), 200L, sessionKey = -61L))
        assertNull(
            ScanTraceboxReceipt.project(
                log(entry.replace("count=null", "count=private"), FIELD_TEMPLATE),
                200L,
                sessionKey = -61L,
            ),
        )
    }

    private fun log(message: String, fingerprint: ULong, privacyFlags: UInt = 0u) = GeneratedLogRecord(
        level = 3u,
        category = 0u,
        template_fingerprint = fingerprint,
        rendered_message = message,
        privacy_flags = privacyFlags,
        monotonic_time_ns = 1_000_000uL,
        duration_ns = 0uL,
        outcome = 0u,
    )

    private companion object {
        const val OCR_TEMPLATE = 0xc202de2a0fb12664uL
        const val FIELD_TEMPLATE = 0x599ac84e6ff5d788uL
        const val REQUEST_TEMPLATE = 0xd91ab636dea89e7fuL
    }
}

package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrTextBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BagOcrDraftFieldsTest {
    @Test
    fun `uses table geometry instead of OCR order and keeps the printed pair together`() {
        val fields = BagOcrDraftFields.read(listOf(
            line("ORIGIN", 12, 10, 26),
            line("PROCESS", 12, 40, 34),
            line("REGION", 12, 65, 34),
            line("ROAST", 12, 90, 33),
            line("Brazil", 62, 11, 22),
            line("Washed", 62, 40, 25),
            line("Cerrado", 62, 65, 33),
            line("Light Roast", 62, 90, 35),
        )).associateBy { it.field }

        val origin = fields.getValue("origin")
        assertEquals("Brazil", origin.value)
        assertEquals("ORIGIN\nBrazil", origin.source.text)
        assertEquals(12, origin.source.leftPx)
        assertEquals(72, origin.source.widthPx)
        assertEquals("Washed", fields.getValue("processType").value)
        assertEquals("Cerrado", fields.getValue("region").value)
        assertEquals("Light Roast", fields.getValue("roastLevel").value)
        assertEquals("ROAST\nLight Roast", fields.getValue("roastLevel").source.text)
    }

    @Test
    fun `reads stacked captions and inline dates while ignoring a roast scale`() {
        val fields = BagOcrDraftFields.read(listOf(
            line("NET WEIGHT", 10, 10, 30),
            line("ROAST DATE", 60, 10, 32),
            line("250 g", 10, 26, 18),
            line("2026-10-06", 60, 26, 29),
            line("Best before 2027-01-06", 10, 59, 74),
            line("ROAST PROFILE", 10, 82, 35),
            line("Light     Dark", 10, 95, 35),
        )).associate { it.field to it.value }

        assertEquals(mapOf("weight" to "250 g", "roastDate" to "2026-10-06", "expiryDate" to "2027-01-06"), fields)
    }

    @Test
    fun `leaves role ambiguous text and conflicting readings unset`() {
        val fields = BagOcrDraftFields.read(listOf(
            line("ATLAS", 35, 5, 24),
            line("ROASTERY", 35, 21, 23),
            line("Fresh Coffee", 32, 36, 34),
            line("Origin: Colombia", 12, 59, 40),
            line("Origin: Brazil", 12, 73, 38),
            line("Roast: Buy two bags", 12, 87, 38),
            line("Weight: 250 g / 12 oz", 12, 102, 49),
            line("Best before 2027-01-06 / 2027-02-06", 12, 117, 61),
            line("Name: Contact person", 12, 132, 51),
            line("Ask us about our roastery", 12, 147, 51),
        )).associate { it.field to it.value }

        assertEquals(mapOf("roaster" to "ATLAS ROASTERY"), fields)
        assertFalse("name" in fields)
        assertTrue(BagOcrDraftFields.read(emptyList()).isEmpty())
    }

    private fun line(text: String, left: Int, top: Int, width: Int) = OcrTextBlock(
        text = text,
        heightPx = 10,
        topPx = top,
        leftPx = left,
        widthPx = width,
        imageWidthPx = 160,
        imageHeightPx = 200,
    )
}
